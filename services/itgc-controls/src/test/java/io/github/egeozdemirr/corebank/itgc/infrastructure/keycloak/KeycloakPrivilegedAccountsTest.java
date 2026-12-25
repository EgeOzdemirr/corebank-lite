package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.AccountSystem;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccount;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.RoleChange;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** Who is privileged in the realm, with answers in the form the live admin API gives them (26.8). */
class KeycloakPrivilegedAccountsTest {

    private static final int PAGE_SIZE = 50;
    private static final Instant NOW = Instant.parse("2026-12-25T06:00:00Z");
    /** NOW less the window of 30 days, in milliseconds. */
    private static final String SINCE = "1795586400000";
    private static final String OWN = "00000000-0000-4000-8000-000000000001";
    private static final String ADMIN = "00000000-0000-4000-8000-000000000002";
    private static final String CLERK = "00000000-0000-4000-8000-000000000003";
    private static final String HIDDEN = "00000000-0000-4000-8000-000000000004";
    private static final String GRANTED = "00000000-0000-4000-8000-000000000005";
    private static final String DELETED = "00000000-0000-4000-8000-000000000006";
    private static final String NOTHING = "[]";

    private final RestClient.Builder builder = RestClient.builder().baseUrl(TestKeycloak.REALM);
    private final MockRestServiceServer keycloak = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true)
            .build();
    private final SourceReader reader = new SourceReader(builder, () -> "the-token");
    private final KeycloakProperties properties = TestKeycloak.properties(PAGE_SIZE, "itgc-controls");
    private final KeycloakRoleChanges roleChanges = new KeycloakRoleChanges(reader, properties,
            JsonMapper.builder().build(), Clock.fixed(NOW, ZoneOffset.UTC));
    private final KeycloakPrivilegedAccounts source = new KeycloakPrivilegedAccounts(reader,
            new KeycloakAccounts(reader, properties), roleChanges, properties);

    @BeforeEach
    void ownAccount() {
        answer("/users?briefRepresentation=true&exact=true&username=service-account-itgc-controls",
                "[" + user(OWN, "service-account-itgc-controls") + "]");
    }

    @Test
    void findsManagersServiceAccounts_andTheServiceAccountsKeycloakDoesNotList() {
        answer("/users/" + OWN + "/role-mappings", """
                {"realmMappings": [{"name": "ITGC_COLLECTOR"}],
                 "clientMappings": {"realm-management": {"id": "rm", "mappings": []}}}""");
        answer("/users?briefRepresentation=true&first=0&max=50",
                "[" + user(ADMIN, "useradmin1") + "," + user(CLERK, "clerk") + "]");
        answer("/clients/rm/roles", "[{\"name\": \"realm-admin\"}, {\"name\": \"view-users\"}]");
        answer("/clients/rm/roles/realm-admin/users?first=0&max=50",
                "[" + user(HIDDEN, "service-account-forgotten") + "]");
        answer("/clients/rm/roles/view-users/users?first=0&max=50",
                "[" + user(OWN, "service-account-itgc-controls") + "]");
        roleEvents(event(GRANTED, "CREATE", "AUDIT_READ"), event(DELETED, "CREATE", "AUDIT_READ"),
                event(CLERK, "DELETE", "TRANSFER_APPROVE"));
        answer("/users/" + GRANTED, user(GRANTED, "service-account-new"));
        keycloak.expect(ExpectedCount.once(), requestTo(TestKeycloak.REALM + "/users/" + DELETED))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        roles(OWN, "ITGC_COLLECTOR", "view-users");
        roles(ADMIN, "USER_ADMIN", "query-users");
        roles(CLERK, "TRANSFER_APPROVE", null);
        roles(HIDDEN, null, "realm-admin");
        roles(GRANTED, "AUDIT_READ", null);

        assertThat(source.privilegedAccounts()).containsExactlyInAnyOrder(
                account(OWN, "service-account-itgc-controls", "SERVICE", "ITGC_COLLECTOR",
                        "realm-management/view-users"),
                account(ADMIN, "useradmin1", "PERSON", "USER_ADMIN", "realm-management/query-users"),
                account(HIDDEN, "service-account-forgotten", "SERVICE", "realm-management/realm-admin"),
                account(GRANTED, "service-account-new", "SERVICE", "AUDIT_READ"));
        keycloak.verify();
    }

    /** Without the permission Keycloak answers 200 and {}: the control would see no realm administrator either. */
    @Test
    void hiddenManagementRoles_endTheControl() {
        answer("/users/" + OWN + "/role-mappings", "{}");

        assertThatThrownBy(source::privilegedAccounts).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason())
                        .isEqualTo(UnavailableReason.OWN_RIGHTS_NOT_VISIBLE));
    }

    @Test
    void aRoleChangeNamesWhoWhomWhatAndWhen() {
        roleEvents(event(CLERK, "CREATE", "USER_ADMIN"), event(CLERK, "DELETE", "USER_ADMIN"),
                """
                {"id": "group", "time": 1798149161035, "operationType": "CREATE", "authDetails": {"userId": "root"},
                 "resourcePath": "groups/9a000000-0000-4000-8000-000000000001/role-mappings/realm"}""");

        assertThat(roleChanges.recent()).containsExactly(
                new RoleChange("event of " + CLERK, Instant.ofEpochMilli(1798149161035L), RoleChange.Kind.GRANTED,
                        "root", CLERK, Set.of("USER_ADMIN")),
                new RoleChange("event of " + CLERK, Instant.ofEpochMilli(1798149161035L), RoleChange.Kind.REVOKED,
                        "root", CLERK, Set.of("USER_ADMIN")));
    }

    @Test
    void anUnreadableRoleChange_endsTheControl() {
        roleEvents("""
                {"id": "e", "time": 1, "operationType": "CREATE", "authDetails": {"userId": "root"},
                 "resourcePath": "users/%s/role-mappings/realm", "representation": "not JSON"}""".formatted(CLERK));

        assertThatThrownBy(roleChanges::recent).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(UnavailableReason.UNEXPECTED_ANSWER));
    }

    private static PrivilegedAccount account(String id, String login, String kind, String... privileges) {
        return new PrivilegedAccount(AccountSystem.KEYCLOAK, new Subject(id, login), true, Set.of(privileges),
                Map.of("kind", kind));
    }

    private void roles(String userId, String realmRole, String managementRole) {
        answer("/users/" + userId + "/role-mappings/realm/composite", realmRole == null
                ? "[{\"name\": \"default-roles-corebank\"}]"
                : "[{\"name\": \"default-roles-corebank\"}, {\"name\": \"" + realmRole + "\"}]");
        answer("/users/" + userId + "/role-mappings/clients/rm/composite",
                managementRole == null ? NOTHING : "[{\"name\": \"" + managementRole + "\"}]");
    }

    private void roleEvents(String... events) {
        answer("/admin-events?resourceTypes=REALM_ROLE_MAPPING&resourceTypes=CLIENT_ROLE_MAPPING&dateFrom=" + SINCE
                + "&first=0&max=50", "[" + String.join(",", events) + "]");
    }

    private void answer(String path, String json) {
        keycloak.expect(ExpectedCount.manyTimes(), requestTo(TestKeycloak.REALM + path))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private static String user(String id, String login) {
        return "{\"id\": \"%s\", \"username\": \"%s\", \"enabled\": true}".formatted(id, login);
    }

    private static String event(String accountId, String operation, String role) {
        return """
                {"id": "event of %1$s", "time": 1798149161035, "operationType": "%2$s",
                 "resourceType": "REALM_ROLE_MAPPING", "resourcePath": "users/%1$s/role-mappings/realm",
                 "authDetails": {"realmId": "master", "userId": "root", "ipAddress": "172.17.0.1"},
                 "representation": "[{\\"id\\":\\"r\\",\\"name\\":\\"%3$s\\"}]"}"""
                .formatted(accountId, operation, role);
    }
}
