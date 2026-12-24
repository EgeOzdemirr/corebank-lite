package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Keycloak's answers as the live admin API gives them (26.8), silent refusals included. */
class KeycloakUserDirectoryTest {

    private static final String REALM = "http://keycloak.test/admin/realms/corebank";
    private static final String OWN_LOGIN = "service-account-itgc-controls";
    private static final String COLLECTOR = "[{\"id\": \"r1\", \"name\": \"ITGC_COLLECTOR\"}]";
    private static final int PAGE_SIZE = 2;

    private final RestClient.Builder builder = RestClient.builder().baseUrl(REALM);
    private final MockRestServiceServer keycloak = MockRestServiceServer.bindTo(builder).build();
    private final KeycloakUserDirectory directory = new KeycloakUserDirectory(
            new KeycloakAdminReader(builder.build(), () -> "the-token"),
            new KeycloakProperties(URI.create(REALM), Duration.ofSeconds(1), PAGE_SIZE, "itgc-controls",
                    List.of("itgc-controls", "not-there")));

    @Test
    void readsEveryPageOfPeopleAndTheKnownServiceAccounts() {
        ownRolesVisible();
        page(0, user("u1", "anna", true), user("u2", "berk", false));
        page(2, user("u3", "cem", true));
        roles("u1", "[{\"name\": \"AML_ANALYST\"}, {\"name\": \"AML_SUPERVISOR\"}]");
        roles("u2", "[]");
        gone("u3");
        serviceAccount(OWN_LOGIN, user("s1", OWN_LOGIN, true));
        roles("s1", COLLECTOR);
        serviceAccount("service-account-not-there");

        assertThat(directory.accounts()).containsExactly(
                new UserAccount(new Subject("u1", "anna"), AccountKind.PERSON, true,
                        Set.of("AML_ANALYST", "AML_SUPERVISOR")),
                new UserAccount(new Subject("u2", "berk"), AccountKind.PERSON, false, Set.of()),
                new UserAccount(new Subject("s1", OWN_LOGIN), AccountKind.SERVICE, true, Set.of("ITGC_COLLECTOR")));
        keycloak.verify();
    }

    /** Keycloak answers 200 and an empty list where a right is missing; that is no proof that nobody holds a role. */
    @Test
    void hiddenOwnRoles_endTheControl() {
        serviceAccount(OWN_LOGIN, user("s1", OWN_LOGIN, true));
        roles("s1", "[]");

        assertUnavailable(UnavailableReason.OWN_RIGHTS_NOT_VISIBLE);
    }

    @Test
    void anOwnAccountThatIsNotFound_endsTheControl() {
        serviceAccount(OWN_LOGIN);

        assertUnavailable(UnavailableReason.OWN_RIGHTS_NOT_VISIBLE);
    }

    @Test
    void aRefusal_aFailure_andAnUnreadableAnswer_areToldApart() {
        keycloak.expect(anything()).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertUnavailable(UnavailableReason.ACCESS_REFUSED);

        keycloak.reset();
        keycloak.expect(anything()).andRespond(withServerError());
        assertUnavailable(UnavailableReason.UNEXPECTED_ANSWER);

        keycloak.reset();
        keycloak.expect(anything()).andRespond(withSuccess("<html>", MediaType.TEXT_HTML));
        assertUnavailable(UnavailableReason.UNEXPECTED_ANSWER);

        keycloak.reset();
        keycloak.expect(anything()).andRespond(withException(new IOException("connection refused")));
        assertUnavailable(UnavailableReason.NO_ANSWER);
    }

    @Test
    void theOwnClientMustBeAKnownServiceClient() {
        URI realm = URI.create(REALM);
        Duration timeout = Duration.ofSeconds(1);
        List<String> clients = List.of("transfer-service");

        assertThatThrownBy(() -> new KeycloakProperties(realm, timeout, PAGE_SIZE, "itgc-controls", clients))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new KeycloakProperties(realm, timeout, 0, "transfer-service", clients))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void ownRolesVisible() {
        serviceAccount(OWN_LOGIN, user("s1", OWN_LOGIN, true));
        roles("s1", COLLECTOR);
    }

    private void page(int first, String... users) {
        answer("/users?briefRepresentation=true&first=" + first + "&max=" + PAGE_SIZE, list(users));
    }

    private void serviceAccount(String login, String... users) {
        answer("/users?briefRepresentation=true&exact=true&username=" + login, list(users));
    }

    private void roles(String userId, String roles) {
        answer("/users/" + userId + "/role-mappings/realm/composite", roles);
    }

    private void gone(String userId) {
        keycloak.expect(requestTo(REALM + "/users/" + userId + "/role-mappings/realm/composite"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
    }

    private void answer(String path, String json) {
        keycloak.expect(requestTo(REALM + path)).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer the-token"))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private void assertUnavailable(UnavailableReason reason) {
        assertThatThrownBy(directory::accounts).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(reason));
    }

    private static String list(String... users) {
        return "[" + String.join(",", users) + "]";
    }

    /** With the fields a brief representation also carries, which the service does not keep. */
    private static String user(String id, String login, boolean enabled) {
        return """
                {"id": "%s", "username": "%s", "firstName": "A", "lastName": "Name", "email": "a@example.test",
                 "enabled": %s, "createdTimestamp": 1798148196461}""".formatted(id, login, enabled);
    }
}
