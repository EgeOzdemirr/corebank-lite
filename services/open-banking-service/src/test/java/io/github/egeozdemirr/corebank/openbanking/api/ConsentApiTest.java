package io.github.egeozdemirr.corebank.openbanking.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentGranted;
import io.github.egeozdemirr.corebank.openbanking.support.ConsentApiTestConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.FakeAccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.support.InMemoryConsents;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingConsentEvents;
import io.github.egeozdemirr.corebank.openbanking.support.TestTokens;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The consent API end to end inside the web layer (ADR-0026): tokens signed like the realm's and checked by the
 * production rules, the real use cases over in-memory ports.
 */
@WebMvcTest({TppConsentController.class, CustomerConsentController.class})
@Import(ConsentApiTestConfiguration.class)
class ConsentApiTest {

    private static final String TPP_CONSENTS = "/api/v1/open-banking/consents";
    private static final String CUSTOMER_CONSENTS = "/api/v1/open-banking/customer/consents";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private FakeAccountDirectory accounts;

    @Autowired
    private RecordingConsentEvents events;

    @Autowired
    private InMemoryConsents consents;

    private final UUID firstAccount = UUID.randomUUID();
    private final UUID secondAccount = UUID.randomUUID();

    @BeforeEach
    void customerHasTwoOpenAccounts() {
        accounts.reset();
        consents.clear();
        events.clear();
        accounts.open(new AccountId(firstAccount), new CustomerId(TestTokens.CUSTOMER));
        accounts.open(new AccountId(secondAccount), new CustomerId(TestTokens.CUSTOMER));
    }

    @Test
    void tpp_requestsAConsent_namedByItsTokenNotTheBody() {
        MvcTestResult result = request(TestTokens.tpp(TestTokens.TPP), body(TestTokens.CUSTOMER)
                .replace("{", "{\"tppClientId\": \"spoofed-tpp\", "));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        String id = id(result);
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo(TPP_CONSENTS + "/" + id);
        assertThat(result).bodyJson().extractingPath("$.tppClientId").isEqualTo(TestTokens.TPP);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("RECEIVED");
        assertThat(result).bodyJson().extractingPath("$.accountIds[1]").isEqualTo(secondAccount.toString());
        assertThat(events.published()).isEmpty();
    }

    @Test
    void tpp_readsItsOwnConsent_butNotAnotherThirdPartys() {
        String id = requestConsent();

        assertThat(mvc.get().uri(TPP_CONSENTS + "/" + id).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.tpp(TestTokens.TPP)))).hasStatusOk();
        MvcTestResult other = mvc.get().uri(TPP_CONSENTS + "/" + id).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.tpp(TestTokens.OTHER_TPP))).exchange();
        assertThat(other).hasStatus(HttpStatus.NOT_FOUND).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(other).bodyJson().extractingPath("$.errorCode").isEqualTo("CONSENT_NOT_FOUND");
    }

    @Test
    void customer_listsAndAuthorises_publishingConsentGranted() {
        String id = requestConsent();

        assertThat(customer(mvc.get(), CUSTOMER_CONSENTS, TestTokens.CUSTOMER)).bodyJson()
                .extractingPath("$[0].id").isEqualTo(id);
        MvcTestResult authorised = customer(mvc.post(), CUSTOMER_CONSENTS + "/" + id + "/authorisation",
                TestTokens.CUSTOMER);

        assertThat(authorised).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("AUTHORISED");
        assertThat(events.published().getLast().event()).isInstanceOf(ConsentGranted.class);
        assertThat(events.published().getLast().actor().principal()).isEqualTo(TestTokens.CUSTOMER.toString());
    }

    @Test
    void customer_rejectsAndRevokes_publishingConsentClosed() {
        String rejected = requestConsent();
        String revoked = requestConsent();
        customer(mvc.post(), CUSTOMER_CONSENTS + "/" + revoked + "/authorisation", TestTokens.CUSTOMER);

        assertThat(customer(mvc.post(), CUSTOMER_CONSENTS + "/" + rejected + "/rejection", TestTokens.CUSTOMER))
                .hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("REJECTED");
        assertThat(customer(mvc.post(), CUSTOMER_CONSENTS + "/" + revoked + "/revocation", TestTokens.CUSTOMER))
                .hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("REVOKED");
        assertThat(events.published().getLast().event()).isInstanceOfSatisfying(ConsentClosed.class,
                closed -> assertThat(closed.reason()).isEqualTo(ConsentStatus.REVOKED));
    }

    @Test
    void anotherCustomer_neitherSeesNorAnswers() {
        String id = requestConsent();

        assertThat(customer(mvc.get(), CUSTOMER_CONSENTS + "/" + id, TestTokens.OTHER_CUSTOMER))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(customer(mvc.post(), CUSTOMER_CONSENTS + "/" + id + "/authorisation", TestTokens.OTHER_CUSTOMER))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(customer(mvc.get(), CUSTOMER_CONSENTS, TestTokens.OTHER_CUSTOMER)).bodyJson()
                .extractingPath("$").asArray().isEmpty();
        assertThat(events.published()).isEmpty();
    }

    @Test
    void stateConflicts_areConflicts() {
        String id = requestConsent();

        MvcTestResult result = customer(mvc.post(), CUSTOMER_CONSENTS + "/" + id + "/revocation", TestTokens.CUSTOMER);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("CONSENT_STATE_CONFLICT");
    }

    @Test
    void foreignAccount_cannotBeAuthorised() {
        accounts.open(new AccountId(secondAccount), new CustomerId(TestTokens.OTHER_CUSTOMER));
        String id = requestConsent();

        MvcTestResult result = customer(mvc.post(), CUSTOMER_CONSENTS + "/" + id + "/authorisation",
                TestTokens.CUSTOMER);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("CONSENT_ACCOUNT_NOT_AVAILABLE");
    }

    @Test
    void accountServiceDown_isServiceUnavailable() {
        String id = requestConsent();
        accounts.goDown();

        MvcTestResult result = customer(mvc.post(), CUSTOMER_CONSENTS + "/" + id + "/authorisation",
                TestTokens.CUSTOMER);

        assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("ACCOUNT_SERVICE_UNAVAILABLE");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"customerId\": \"not-a-uuid\", \"scopes\": [\"ACCOUNT_INFORMATION\"], \"accountIds\": [\"%s\"], "
                + "\"validUntil\": \"2027-01-01T00:00:00Z\"}",
        "{\"customerId\": \"%s\", \"scopes\": [], \"accountIds\": [], \"validUntil\": \"2027-01-01T00:00:00Z\"}",
        "{\"customerId\": \"%s\", \"validUntil\": \"2027-01-01T00:00:00Z\"}",
        "{\"customerId\": \"%s\", \"scopes\": [null], \"accountIds\": [null], "
                + "\"validUntil\": \"2027-01-01T00:00:00Z\"}",
        "{\"customerId\": \"%s\", \"scopes\": [\"UNKNOWN\"], \"accountIds\": [\"%<s\"], "
                + "\"validUntil\": \"2027-01-01T00:00:00Z\"}"})
    void invalidRequests_areBadRequests(String template) {
        MvcTestResult result = request(TestTokens.tpp(TestTokens.TPP), template.formatted(UUID.randomUUID()));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_REQUEST");
    }

    @Test
    void validityBeyondTheMaximum_isAnInvalidConsent() {
        MvcTestResult result = request(TestTokens.tpp(TestTokens.TPP), body(TestTokens.CUSTOMER)
                .replace("2027-01-01T00:00:00Z", "2030-01-01T00:00:00Z"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_CONSENT");
    }

    @Test
    void withoutToken_isUnauthorized() {
        MvcTestResult result = mvc.get().uri(CUSTOMER_CONSENTS).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void eachKindOfCaller_reachesOnlyItsOwnSide() {
        assertThat(customer(mvc.get(), TPP_CONSENTS + "/" + UUID.randomUUID(), TestTokens.CUSTOMER))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(CUSTOMER_CONSENTS).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.tpp(TestTokens.TPP)))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(request(TestTokens.staff(), body(TestTokens.CUSTOMER))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(CUSTOMER_CONSENTS).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.staff()))).hasStatus(HttpStatus.FORBIDDEN);
    }

    /** Only the server acts as the system (ADR-0008); a token claiming it is no valid token at all. */
    @Test
    void tokenClaimingASystemActor_isUnauthorized() {
        String token = TestTokens.forSubject("system:consent-expiry").customerId(TestTokens.CUSTOMER.toString()).sign();

        assertThat(mvc.get().uri(CUSTOMER_CONSENTS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void customerIdThatIsNoUuid_isUnauthorized() {
        String token = TestTokens.forSubject("user-1").customerId("not-a-uuid").sign();

        assertThat(mvc.get().uri(CUSTOMER_CONSENTS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void tppTokenWithoutAUsableClientId_isUnauthorized() {
        String withoutClient = TestTokens.forSubject("tpp-1").roles("OB_TPP").sign();
        String invalidClient = TestTokens.forSubject("tpp-1").roles("OB_TPP").authorizedParty("Not Valid").sign();

        assertThat(request(withoutClient, body(TestTokens.CUSTOMER))).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(request(invalidClient, body(TestTokens.CUSTOMER))).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void tokenForAnotherAudience_isUnauthorized() {
        String token = TestTokens.forSubject("user-1").customerId(TestTokens.CUSTOMER.toString())
                .audience("transfer-service").sign();

        assertThat(mvc.get().uri(CUSTOMER_CONSENTS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private String requestConsent() {
        return id(request(TestTokens.tpp(TestTokens.TPP), body(TestTokens.CUSTOMER)));
    }

    private MvcTestResult request(String token, String body) {
        return mvc.post().uri(TPP_CONSENTS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private static MvcTestResult customer(MockMvcTester.MockMvcRequestBuilder request, String path, UUID customer) {
        return request.uri(path).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.customer(customer)))
                .exchange();
    }

    private String body(UUID customer) {
        return """
                {"customerId": "%s", "scopes": ["ACCOUNT_INFORMATION"], "accountIds": ["%s", "%s"],
                 "validUntil": "2027-01-01T00:00:00Z"}
                """.formatted(customer, firstAccount, secondAccount);
    }

    private static String id(MvcTestResult result) {
        return result.getResponse().getHeader(HttpHeaders.LOCATION).substring(TPP_CONSENTS.length() + 1);
    }
}
