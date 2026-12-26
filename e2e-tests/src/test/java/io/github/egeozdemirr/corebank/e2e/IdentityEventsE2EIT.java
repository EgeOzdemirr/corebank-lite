package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.RealmVisitor;
import io.github.egeozdemirr.corebank.e2e.support.TemporaryPerson;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

/**
 * Keycloak's login and administration events in the audit chain (ADR-0035): logins, refused logins of people and of
 * services, and changes of rights, with ids and codes only; nothing somebody typed. That a loss of Keycloak's events is
 * on record too is tested where they are deleted, in {@link ItgcControlsE2EIT}.
 */
class IdentityEventsE2EIT {

    /** audit-service reads the events every two seconds here. */
    private static final Duration RECORDED = Duration.ofSeconds(30);
    private static final int OK = 200;
    /** What OAuth answers a person's refused login with; a client's is a 401. */
    private static final int INVALID_GRANT = 400;
    private static final int UNAUTHORIZED = 401;
    private static final String USER_EVENT = "IdentityUserEvent";
    private static final String ADMINISTRATION_EVENT = "IdentityAdministrationEvent";
    private static final PersonalData PERSONAL_DATA = new PersonalData();

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final RealmVisitor visitor = new RealmVisitor(environment);

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    @Test
    void aLogin_isOnRecordWithTheAccount() {
        assertThat(visitor.logIn("auditor1", environment.demoUserPassword())).isEqualTo(OK);

        await().atMost(RECORDED).untilAsserted(() -> assertThat(recorded(USER_EVENT)).anySatisfy(record -> {
            assertThat(payload(record, "type")).isEqualTo("LOGIN");
            assertThat(payload(record, "clientId")).isEqualTo("corebank-cli");
            assertThat(record.path("actorUserId").asString()).isEqualTo(client.auditorId());
            assertThat(record.path("topic").asString()).isEqualTo("keycloak:corebank/events");
        }));
    }

    @Test
    void aServiceWithAWrongSecret_isOnRecord() {
        assertThat(visitor.logInAsClient("transfer-service", "not-its-secret")).isEqualTo(UNAUTHORIZED);

        await().atMost(RECORDED).untilAsserted(() -> assertThat(recorded(USER_EVENT)).anySatisfy(record -> {
            assertThat(payload(record, "type")).isEqualTo("CLIENT_LOGIN_ERROR");
            assertThat(payload(record, "error")).isEqualTo("invalid_client_credentials");
            assertThat(payload(record, "clientId")).isEqualTo("transfer-service");
        }));
    }

    /** People type names and passwords into the wrong field: what was typed is in no record and no service's log. */
    @Test
    void whatWasTypedIntoARefusedLogin_isNotRecorded() {
        String typedName = PERSONAL_DATA.remember("ayse-" + UUID.randomUUID() + "@example.com");
        String typedClient = PERSONAL_DATA.remember("ayse-" + UUID.randomUUID());
        assertThat(visitor.logIn(typedName, "wrong")).isEqualTo(INVALID_GRANT);
        assertThat(visitor.logInAsClient(typedClient, "wrong")).isEqualTo(UNAUTHORIZED);

        await().atMost(RECORDED).untilAsserted(() -> assertThat(recorded(USER_EVENT))
                .anySatisfy(record -> assertThat(payload(record, "error")).isEqualTo("user_not_found"))
                .anySatisfy(record -> {
                    assertThat(payload(record, "error")).isEqualTo("client_not_found");
                    assertThat(payload(record, "clientId")).isEqualTo("withheld");
                }));
        assertThat(client.auditRecordsOfType(USER_EVENT).body().toString()).doesNotContain(PERSONAL_DATA.values());
        PERSONAL_DATA.assertNotLogged(environment);
    }

    @Test
    void aGrantedRole_isOnRecordWithTheRoleAndTheAccount_andTheChainHolds() {
        String account;
        String login;
        try (TemporaryPerson person = TemporaryPerson.holding(environment, "AUDIT_READ")) {
            account = person.id();
            login = person.login();
        }

        await().atMost(RECORDED).untilAsserted(() -> assertThat(recorded(ADMINISTRATION_EVENT))
                .filteredOn(record -> payload(record, "resourcePath").startsWith("users/" + account))
                .extracting(record -> payload(record, "operation") + " " + payload(record, "resourceType"))
                .containsExactlyInAnyOrder("CREATE USER", "CREATE REALM_ROLE_MAPPING", "DELETE USER"));
        assertThat(recorded(ADMINISTRATION_EVENT))
                .anySatisfy(record -> {
                    assertThat(payload(record, "resourcePath")).startsWith("users/" + account);
                    assertThat(record.path("message").path("payload").path("roles").path(0).asString())
                            .isEqualTo("AUDIT_READ");
                });
        assertThat(client.auditRecordsOfType(ADMINISTRATION_EVENT).body().toString()).doesNotContain(login);
        assertThat(client.verifyAuditTrail().text("status")).isEqualTo("VALID");
    }

    /** view-events and nothing else, and only with a token asked for with the scope of the admin API. */
    @ParameterizedTest
    @CsvSource({"GET, /events, 200", "GET, /admin-events, 200", "GET, /users, 403", "GET, /clients, 403",
        "GET, /roles, 403", "DELETE, /events, 403", "DELETE, /admin-events, 403"})
    void itsClientReadsTheEventsAndNothingElse(String method, String path, int status) {
        assertThat(visitor.administer(method, path, visitor.auditServiceRealmToken())).isEqualTo(status);
        assertThat(visitor.administer(method, path, visitor.auditServiceOrdinaryToken())).isEqualTo(UNAUTHORIZED);
    }

    @Test
    void noServiceAcceptsItsToken() {
        for (String token : List.of(visitor.auditServiceRealmToken(), visitor.auditServiceOrdinaryToken())) {
            assertThat(client.verifyAuditTrailWith(token).status()).isEqualTo(UNAUTHORIZED);
        }
    }

    private List<JsonNode> recorded(String eventType) {
        Response records = client.auditRecordsOfType(eventType);
        assertThat(records.status()).as(records.body().toString()).isEqualTo(OK);
        return records.body().path("records").valueStream().toList();
    }

    private static String payload(JsonNode record, String field) {
        return record.path("message").path("payload").path(field).asString();
    }
}
