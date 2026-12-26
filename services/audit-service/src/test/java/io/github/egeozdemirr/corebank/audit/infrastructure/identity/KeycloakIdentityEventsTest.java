package io.github.egeozdemirr.corebank.audit.infrastructure.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.github.egeozdemirr.corebank.audit.application.IdentityEventsUnavailableException;
import io.github.egeozdemirr.corebank.audit.domain.identity.AdministrationEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import io.github.egeozdemirr.corebank.audit.domain.identity.UserEvent;
import io.github.egeozdemirr.corebank.security.ServiceTokenUnavailableException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** Answers as Keycloak 26.8.2 gives them, with the names, addresses and typed text that must go no further. */
class KeycloakIdentityEventsTest {

    private static final String REALM = "http://keycloak.test/admin/realms/corebank";
    private static final Instant FROM = Instant.ofEpochMilli(1_798_319_318_000L);
    private static final String PAGE = "?dateFrom=1798319318000&direction=asc&max=50";
    private static final int LIMIT = 50;
    private static final UUID EVENT = UUID.fromString("2ed6977f-8992-4f1c-ab0c-2d7cfde127c0");
    private static final String ACCOUNT = "a1000000-0000-4000-8000-000000000007";
    private static final String ADMINISTRATOR = "0cc0385d-b39e-4f2b-9f16-68b9fefc8e71";
    private static final String MASTER = "cbb505e8-5bca-4b2d-bdc9-25d032c4cf62";
    private static final String NEEDED = """
            "LOGIN","LOGIN_ERROR","LOGOUT","CLIENT_LOGIN_ERROR","CODE_TO_TOKEN_ERROR","UPDATE_PASSWORD",
            "UPDATE_CREDENTIAL","REMOVE_CREDENTIAL","IMPERSONATE","USER_DISABLED_BY_TEMPORARY_LOCKOUT",
            "USER_DISABLED_BY_PERMANENT_LOCKOUT\"""";

    private final RestClient.Builder http = RestClient.builder().baseUrl(REALM);
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    private final KeycloakIdentityEvents events = new KeycloakIdentityEvents(
            new KeycloakAdminReader(http, () -> "a-token"), JsonMapper.builder().build());

    @Test
    void aRefusedLogin_isReadWithoutTheTypedNameAndTheAddress() {
        answer("/events" + PAGE, """
                [{"id":"%s","time":1798319318143,"type":"LOGIN_ERROR","realmId":"r","clientId":"corebank-cli",
                  "ipAddress":"203.0.113.7","error":"user_not_found",
                  "details":{"auth_method":"openid-connect","username":"somebody@example.com"}}]""".formatted(EVENT));

        assertThat(events.readFrom(IdentityEventSource.USERS, FROM, LIMIT)).containsExactly(new UserEvent(EVENT,
                Instant.ofEpochMilli(1_798_319_318_143L), "LOGIN_ERROR", "user_not_found", "corebank-cli", null));
        server.verify();
    }

    @Test
    void aGrantedRole_isReadWithTheRoleAndWhoGaveIt() {
        answer("/admin-events" + PAGE, adminEvent("CREATE", "REALM_ROLE_MAPPING",
                "users/" + ACCOUNT + "/role-mappings/realm", "[{\\\"name\\\":\\\"AUDIT_READ\\\"}]"));

        assertThat(events.readFrom(IdentityEventSource.ADMINISTRATION, FROM, LIMIT)).containsExactly(
                new AdministrationEvent(EVENT, Instant.ofEpochMilli(1_798_319_317_985L), "CREATE",
                        "REALM_ROLE_MAPPING", "users/" + ACCOUNT + "/role-mappings/realm", List.of("AUDIT_READ"),
                        ADMINISTRATOR, MASTER));
    }

    @Test
    void whatAUserLooksLike_isNotRead() {
        answer("/admin-events" + PAGE, adminEvent("CREATE", "USER", "users/" + ACCOUNT,
                "{\\\"username\\\":\\\"ayse\\\",\\\"email\\\":\\\"ayse@example.com\\\"}"));

        assertThat(events.readFrom(IdentityEventSource.ADMINISTRATION, FROM, LIMIT)).singleElement()
                .satisfies(event -> assertThat(event.toString()).doesNotContain("ayse"))
                .extracting(event -> ((AdministrationEvent) event).roles()).isEqualTo(List.of());
    }

    @Test
    void rolesNobodyCanRead_doNotHoldUpTheEvent() {
        answer("/admin-events" + PAGE, adminEvent("DELETE", "CLIENT_ROLE_MAPPING", "users/x", "not json"));

        assertThat(events.readFrom(IdentityEventSource.ADMINISTRATION, FROM, LIMIT)).singleElement()
                .extracting(event -> ((AdministrationEvent) event).roles()).isEqualTo(List.of("unreadable"));
    }

    @ParameterizedTest
    @CsvSource({"true, true, true, true, true", "false, true, true, false, true", "true, false, true, true, false",
            "true, true, false, true, false"})
    void bothListsMustBeSwitchedOn_theAdministrationsWithDetails(boolean users, boolean admin, boolean details,
                                                                boolean usersRecorded, boolean adminRecorded) {
        String config = config(users, NEEDED, admin, details);
        answer("/events/config", config);
        answer("/events/config", config);

        assertThat(events.areRecorded(IdentityEventSource.USERS)).isEqualTo(usersRecorded);
        assertThat(events.areRecorded(IdentityEventSource.ADMINISTRATION)).isEqualTo(adminRecorded);
    }

    @Test
    void aListWithoutRefusedServiceLogins_isNotComplete() {
        answer("/events/config", config(true, NEEDED.replace("\"CLIENT_LOGIN_ERROR\",", ""), true, true));

        assertThat(events.areRecorded(IdentityEventSource.USERS)).isFalse();
    }

    /** The scheduler logs the exception with every cause, and Keycloak's answer can quote what somebody typed. */
    @Test
    void aFailure_carriesOnlyItsKind() {
        server.expect(requestTo(REALM + "/events" + PAGE)).andRespond(withServerError().body("somebody@example.com"));

        assertThatThrownBy(() -> events.readFrom(IdentityEventSource.USERS, FROM, LIMIT))
                .isInstanceOf(IdentityEventsUnavailableException.class).hasMessage("InternalServerError").hasNoCause();
    }

    @Test
    void withoutAToken_orAnAnswer_nothingIsRead() {
        ServiceTokenUnavailableException noToken = mock();
        KeycloakAdminReader withoutToken = new KeycloakAdminReader(RestClient.builder().baseUrl(REALM), () -> {
            throw noToken;
        });
        answer("/events/config", "null");

        assertThatThrownBy(() -> new KeycloakIdentityEvents(withoutToken, JsonMapper.builder().build())
                .areRecorded(IdentityEventSource.USERS)).isInstanceOf(IdentityEventsUnavailableException.class)
                .hasMessageStartingWith("ServiceTokenUnavailableException");
        assertThatThrownBy(() -> events.areRecorded(IdentityEventSource.USERS))
                .isInstanceOf(IdentityEventsUnavailableException.class).hasMessage("EmptyAnswer");
    }

    private void answer(String path, String body) {
        server.expect(requestTo(REALM + path)).andExpect(header("Authorization", "Bearer a-token"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private static String adminEvent(String operation, String resourceType, String path, String representation) {
        return """
                [{"id":"%s","time":1798319317985,"realmId":"r","authDetails":{"realmId":"%s","clientId":"c",
                  "userId":"%s","ipAddress":"203.0.113.7"},"operationType":"%s","resourceType":"%s",
                  "resourcePath":"%s","representation":"%s"}]""".formatted(EVENT, MASTER, ADMINISTRATOR, operation,
                resourceType, path, representation);
    }

    private static String config(boolean users, String types, boolean admin, boolean details) {
        return """
                {"eventsEnabled":%s,"eventsExpiration":7776000,"enabledEventTypes":[%s],"adminEventsEnabled":%s,
                 "adminEventsDetailsEnabled":%s}""".formatted(users, types, admin, details);
    }
}
