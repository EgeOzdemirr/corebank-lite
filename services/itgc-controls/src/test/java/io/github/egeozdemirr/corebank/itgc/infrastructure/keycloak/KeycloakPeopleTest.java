package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Who is staff and who a customer, with answers in the form the live admin API gives them (26.8). */
class KeycloakPeopleTest {

    private static final int PAGE_SIZE = 2;
    private static final String GROUP = "[{\"id\": \"g1\", \"name\": \"customers\", \"path\": \"/customers\"}]";

    private final RestClient.Builder builder = RestClient.builder().baseUrl(TestKeycloak.REALM);
    private final MockRestServiceServer keycloak = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true)
            .build();
    private final SourceReader reader = new SourceReader(builder, () -> "the-token");
    private final KeycloakProperties properties = TestKeycloak.properties(PAGE_SIZE, "itgc-controls");
    private final KeycloakPeople people = new KeycloakPeople(reader, new KeycloakAccounts(reader, properties),
            properties);

    @BeforeEach
    void ownRoles() {
        answer("/users?briefRepresentation=true&exact=true&username=service-account-itgc-controls",
                "[" + user("own", "service-account-itgc-controls") + "]");
        answer("/users/own/role-mappings/realm/composite", "[{\"name\": \"ITGC_COLLECTOR\"}]");
    }

    @Test
    void theGroupsMembersAreCustomers_andTheRolesEverybodyHasAreLeftOut() {
        answer("/groups?exact=true&search=customers", GROUP);
        answer("/groups/g1/members?briefRepresentation=true&first=0&max=2",
                "[" + user("c1", "customer1") + "," + user("c2", "customer2") + "]");
        answer("/groups/g1/members?briefRepresentation=true&first=2&max=2", "[" + user("c3", "customer3") + "]");
        answer("/users?briefRepresentation=true&first=0&max=2",
                "[" + user("c3", "customer3") + "," + user("s1", "checker1") + "]");
        answer("/users?briefRepresentation=true&first=2&max=2", "[]");
        answer("/users/c3/role-mappings/realm/composite",
                "[{\"name\": \"default-roles-corebank\"}, {\"name\": \"TRANSFER_CREATE\"}]");
        answer("/users/s1/role-mappings/realm/composite", "[{\"name\": \"TRANSFER_APPROVE\"}]");

        assertThat(people.people()).containsExactly(person("c3", "customer3", "TRANSFER_CREATE", true),
                person("s1", "checker1", "TRANSFER_APPROVE", false));
    }

    /** Without the group everybody would look like staff; an answer like that is not the realm's. */
    @Test
    void aMissingGroup_endsTheControl() {
        answer("/groups?exact=true&search=customers", "[]");

        assertUnavailable(UnavailableReason.UNEXPECTED_ANSWER);
    }

    /** A realm without people would have no breach either. */
    @Test
    void anEmptyListOfPeople_endsTheControl() {
        answer("/groups?exact=true&search=customers", GROUP);
        answer("/groups/g1/members?briefRepresentation=true&first=0&max=2", "[]");
        answer("/users?briefRepresentation=true&first=0&max=2", "[]");

        assertUnavailable(UnavailableReason.UNEXPECTED_ANSWER);
    }

    @Test
    void anAccountWithoutItsAge_endsTheControl() {
        answer("/groups?exact=true&search=customers", GROUP);
        answer("/groups/g1/members?briefRepresentation=true&first=0&max=2", "[]");
        answer("/users?briefRepresentation=true&first=0&max=2",
                "[{\"id\": \"s1\", \"username\": \"checker1\", \"enabled\": true}]");
        answer("/users/s1/role-mappings/realm/composite", "[]");

        assertUnavailable(UnavailableReason.UNEXPECTED_ANSWER);
    }

    private void assertUnavailable(UnavailableReason reason) {
        assertThatThrownBy(people::people).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(reason));
    }

    private static PersonAccount person(String id, String login, String role, boolean customer) {
        return new PersonAccount(new UserAccount(new Subject(id, login), AccountKind.PERSON, true, Set.of(role)),
                Instant.ofEpochMilli(1700000000000L), customer);
    }

    private static String user(String id, String login) {
        return "{\"id\": \"%s\", \"username\": \"%s\", \"enabled\": true, \"createdTimestamp\": 1700000000000}"
                .formatted(id, login);
    }

    private void answer(String path, String json) {
        keycloak.expect(ExpectedCount.manyTimes(), requestTo(TestKeycloak.REALM + path))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }
}
