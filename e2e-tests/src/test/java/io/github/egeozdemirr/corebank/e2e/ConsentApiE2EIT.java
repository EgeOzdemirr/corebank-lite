package io.github.egeozdemirr.corebank.e2e;

import static io.github.egeozdemirr.corebank.e2e.support.AuditRecords.occurredAt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.Databases;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * Open banking consents through the gateway (ADR-0026): the synthetic third party demo-tpp asks with its client
 * credentials token, customer1 answers with their login, open-banking-service checks the accounts over
 * account-service's gRPC API with its own lookup-only token, and every grant and closing reaches the audit trail with
 * its actor: the customer, or system:consent-expiry.
 */
class ConsentApiE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    private static final String THIRD_PARTY = "demo-tpp";

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final Databases databases = environment.databases();

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    @Test
    void authorisedThenRevokedConsent_isAuditedWithTheCustomerAsActor() {
        String consentId = requestConsentFor(openAccountOfCustomer());

        Response authorised = client.authoriseConsent(consentId);
        assertThat(authorised.status()).as(authorised.body().toString()).isEqualTo(200);
        assertThat(authorised.text("status")).isEqualTo("AUTHORISED");
        assertThat(client.consentSeenByTpp(consentId).text("status")).isEqualTo("AUTHORISED");
        assertThat(client.consentsOfCustomer().body().valueStream().map(consent -> consent.get("id").asString()))
                .contains(consentId);

        Response revoked = client.revokeConsent(consentId);
        assertThat(revoked.status()).isEqualTo(200);
        assertThat(revoked.text("status")).isEqualTo("REVOKED");

        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(auditOf(consentId))
                .containsExactlyInAnyOrder(Map.of("event_type", "ConsentGranted", "actor_user_id", client.customerId()),
                        Map.of("event_type", "ConsentClosed", "actor_user_id", client.customerId())));
        // Two topics, so the chain's order is the order of arrival; the business order is when each occurred.
        List<Map<String, Object>> records = databases.auditRecordsOfConsent(consentId);
        assertThat(records).extracting(row -> row.get("event_type"), row -> row.get("correlation_id"))
                .containsExactlyInAnyOrder(Tuple.tuple("ConsentGranted", authorised.correlationId()),
                        Tuple.tuple("ConsentClosed", revoked.correlationId()));
        assertThat(occurredAt(records, "ConsentGranted")).isBefore(occurredAt(records, "ConsentClosed"));
    }

    @Test
    void rejectedConsent_isAuditedAsClosed() {
        String consentId = requestConsentFor(openAccountOfCustomer());

        Response rejected = client.rejectConsent(consentId);

        assertThat(rejected.status()).isEqualTo(200);
        assertThat(rejected.text("status")).isEqualTo("REJECTED");
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(auditOf(consentId))
                .containsExactly(Map.of("event_type", "ConsentClosed", "actor_user_id", client.customerId())));
    }

    /** The authorisation window is 15 seconds in this environment; the job closes the consent as the system. */
    @Test
    void unansweredConsent_expiresAsTheSystem() {
        String consentId = requestConsentFor(openAccountOfCustomer());

        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(auditOf(consentId))
                .containsExactly(Map.of("event_type", "ConsentClosed", "actor_user_id", "system:consent-expiry")));
        assertThat(client.consentSeenByTpp(consentId).text("status")).isEqualTo("EXPIRED");
        assertThat(client.authoriseConsent(consentId).status()).isEqualTo(409);
    }

    @Test
    void anotherCustomer_neitherSeesNorAuthorisesTheConsent() {
        String consentId = requestConsentFor(openAccountOfCustomer());

        assertThat(client.consentSeenByAnotherCustomer(consentId).status()).isEqualTo(404);
        assertThat(client.authoriseConsentAsAnotherCustomer(consentId).status()).isEqualTo(404);
        assertThat(client.consentSeenByTpp(consentId).text("status")).isEqualTo("RECEIVED");
    }

    /** account-service says whose the account is; a consent naming another customer's account is not granted. */
    @Test
    void consentForAnotherCustomersAccount_cannotBeAuthorised() {
        Response foreign = client.openAccountOfAnotherCustomer("Deniz Sentetik Yabancı", SyntheticTckn.next(), null);
        assertThat(foreign.status()).isEqualTo(201);
        String consentId = requestConsentFor(foreign.text("accountId"));

        Response refused = client.authoriseConsent(consentId);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.text("errorCode")).isEqualTo("CONSENT_ACCOUNT_NOT_AVAILABLE");
        assertThat(refused.body().toString()).doesNotContain(foreign.text("accountId"), foreign.text("iban"));
        assertThat(client.consentSeenByTpp(consentId).text("status")).isEqualTo("RECEIVED");
    }

    private String openAccountOfCustomer() {
        Response account = client.openAccount("Ada Sentetik Rıza", SyntheticTckn.next(), null);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(201);
        return account.text("accountId");
    }

    private String requestConsentFor(String accountId) {
        Response requested = client.requestConsent(client.customerId(), List.of(accountId),
                Instant.now().plus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString());
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(201);
        assertThat(requested.text("status")).isEqualTo("RECEIVED");
        assertThat(requested.text("tppClientId")).isEqualTo(THIRD_PARTY);
        return requested.text("id");
    }

    private List<Map<String, Object>> auditOf(String consentId) {
        return databases.auditRecordsOfConsent(consentId).stream()
                .map(row -> Map.of("event_type", row.get("event_type"), "actor_user_id", row.get("actor_user_id")))
                .toList();
    }
}
