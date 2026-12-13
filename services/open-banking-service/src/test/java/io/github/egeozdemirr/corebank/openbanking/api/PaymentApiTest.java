package io.github.egeozdemirr.corebank.openbanking.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.openbanking.application.TransferState;
import io.github.egeozdemirr.corebank.openbanking.application.TransferStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentInitiated;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import io.github.egeozdemirr.corebank.openbanking.support.ConsentApiTestConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.FakeAccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.support.FakeTransferInitiation;
import io.github.egeozdemirr.corebank.openbanking.support.InMemoryConsents;
import io.github.egeozdemirr.corebank.openbanking.support.InMemoryPayments;
import io.github.egeozdemirr.corebank.openbanking.support.MutableClock;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingPaymentEvents;
import io.github.egeozdemirr.corebank.openbanking.support.TestPayments;
import io.github.egeozdemirr.corebank.openbanking.support.TestTokens;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The payment API (ADR-0026): who may call what, how the Idempotency-Key and the problem details answer, and what
 * each side sees of the payee.
 */
@WebMvcTest({TppPaymentController.class, CustomerPaymentController.class})
@Import(ConsentApiTestConfiguration.class)
class PaymentApiTest {

    private static final String TPP_PAYMENTS = "/api/v1/open-banking/payments";
    private static final String CUSTOMER_PAYMENTS = "/api/v1/open-banking/customer/payments";
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private FakeAccountDirectory accounts;

    @Autowired
    private InMemoryConsents consents;

    @Autowired
    private InMemoryPayments payments;

    @Autowired
    private RecordingPaymentEvents events;

    @Autowired
    private FakeTransferInitiation transfers;

    @Autowired
    private MutableClock clock;

    private final UUID debtor = UUID.randomUUID();
    private final String creditorIban = TestPayments.nextCreditorIban().value();
    private Consent consent;

    @BeforeEach
    void customerAuthorisedAPaymentConsent() {
        accounts.reset();
        consents.clear();
        payments.clear();
        events.clear();
        transfers.reset();
        accounts.open(new AccountId(debtor), new CustomerId(TestTokens.CUSTOMER));
        consent = authorisedConsent(Set.of(ConsentScope.PAYMENT_INITIATION));
    }

    @Test
    void tpp_initiatesAPayment_andARepeatWithTheSameKeyAnswersTheSamePayment() {
        MvcTestResult created = requestPayment("key-1", body(consent.id().value(), "125.50"));
        String id = id(created);
        MvcTestResult repeated = requestPayment("key-1", body(consent.id().value(), "125.50"));

        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo(TPP_PAYMENTS + "/" + id);
        assertThat(created).bodyJson().extractingPath("$.status").isEqualTo("RECEIVED");
        assertThat(created).bodyJson().extractingPath("$.amount.amount").isEqualTo("125.50");
        assertThat(created).bodyText().as("the third party gets no payee back")
                .doesNotContain(creditorIban).doesNotContain("creditor");
        assertThat(repeated).hasStatusOk().bodyJson().extractingPath("$.id").isEqualTo(id);
        MvcTestResult reused = requestPayment("key-1", body(consent.id().value(), "999.00"));
        assertThat(reused).hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void tpp_mustSendAValidKeyAndBody() {
        assertThat(mvc.post().uri(TPP_PAYMENTS).header(HttpHeaders.AUTHORIZATION, tppToken())
                .contentType(MediaType.APPLICATION_JSON).content(body(consent.id().value(), "1.00")))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(requestPayment("not a key!", body(consent.id().value(), "1.00")))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(requestPayment("key-1", body(consent.id().value(), "1.5"))).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(requestPayment("key-2", body(consent.id().value(), "1.00").replace(creditorIban,
                "TR000000000000000000000000"))).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
                .extractingPath("$.errorCode").isEqualTo("INVALID_PAYMENT");
        assertThat(payments.findByCustomer(new CustomerId(TestTokens.CUSTOMER))).isEmpty();
    }

    @Test
    void consentWithoutThePaymentScope_isForbidden_andAnotherAccountIsAConflict() {
        Consent informationOnly = authorisedConsent(Set.of(ConsentScope.ACCOUNT_INFORMATION));

        assertThat(requestPayment("key-1", body(informationOnly.id().value(), "1.00")))
                .hasStatus(HttpStatus.FORBIDDEN).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("CONSENT_SCOPE_MISSING");
        assertThat(requestPayment("key-2", body(consent.id().value(), "1.00")
                .replace(debtor.toString(), UUID.randomUUID().toString())))
                .hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("PAYMENT_ACCOUNT_NOT_AVAILABLE");
    }

    @Test
    void customer_seesThePayee_authorises_andTheTppSeesTheTransfer() {
        String id = id(requestPayment("key-1", body(consent.id().value(), "125.50")));

        MvcTestResult seen = customer(mvc.get(), CUSTOMER_PAYMENTS + "/" + id, TestTokens.CUSTOMER);
        assertThat(seen).hasStatusOk().bodyJson().extractingPath("$.creditorIban").isEqualTo(creditorIban);
        assertThat(customer(mvc.get(), CUSTOMER_PAYMENTS, TestTokens.CUSTOMER)).bodyJson()
                .extractingPath("$[0].tppClientId").isEqualTo(TestTokens.TPP);

        MvcTestResult authorised = customer(mvc.post(), CUSTOMER_PAYMENTS + "/" + id + "/authorisation",
                TestTokens.CUSTOMER);

        assertThat(authorised).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("AUTHORISED");
        assertThat(authorised).bodyJson().extractingPath("$.creditorIban").isNull();
        assertThat(transfers.requests()).singleElement().satisfies(sent -> assertThat(sent.progress().authorisedBy())
                .hasValueSatisfying(login -> assertThat(login.value()).isEqualTo("user-" + TestTokens.CUSTOMER)));
        assertThat(events.published()).singleElement()
                .satisfies(published -> assertThat(published.event()).isInstanceOf(PaymentInitiated.class));
        TransferId transfer = transfers.transferOf(new PaymentId(UUID.fromString(id))).orElseThrow();
        transfers.setState(transfer, new TransferState(TransferStatus.PENDING_APPROVAL, null));
        MvcTestResult followed = mvc.get().uri(TPP_PAYMENTS + "/" + id).header(HttpHeaders.AUTHORIZATION, tppToken())
                .exchange();
        assertThat(followed).hasStatusOk().bodyJson().extractingPath("$.transfer.status")
                .isEqualTo("PENDING_APPROVAL");
        assertThat(followed).bodyJson().extractingPath("$.transferId").isEqualTo(transfer.value().toString());
    }

    @Test
    void refusedPayment_showsTransferServicesCodeToTheTpp() {
        String id = id(requestPayment("key-1", body(consent.id().value(), "125.50")));
        transfers.refuseWith("DAILY_LIMIT_EXCEEDED");

        assertThat(customer(mvc.post(), CUSTOMER_PAYMENTS + "/" + id + "/authorisation", TestTokens.CUSTOMER))
                .hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("FAILED");
        MvcTestResult followed = mvc.get().uri(TPP_PAYMENTS + "/" + id).header(HttpHeaders.AUTHORIZATION, tppToken())
                .exchange();
        assertThat(followed).bodyJson().extractingPath("$.failureReason").isEqualTo("DAILY_LIMIT_EXCEEDED");
        assertThat(followed).bodyJson().extractingPath("$.transfer").isNull();
    }

    @Test
    void unknownOutcome_answersAuthorising_andTheStatusReadAnswers503WhileTransferServiceIsDown() {
        String unknown = id(requestPayment("key-1", body(consent.id().value(), "125.50")));
        String authorised = id(requestPayment("key-2", body(consent.id().value(), "125.50")));
        customer(mvc.post(), CUSTOMER_PAYMENTS + "/" + authorised + "/authorisation", TestTokens.CUSTOMER);
        transfers.createButLoseAnswers();

        assertThat(customer(mvc.post(), CUSTOMER_PAYMENTS + "/" + unknown + "/authorisation", TestTokens.CUSTOMER))
                .hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("AUTHORISING");
        assertThat(mvc.get().uri(TPP_PAYMENTS + "/" + unknown).header(HttpHeaders.AUTHORIZATION, tppToken()))
                .as("no transfer known yet, nothing to ask").hasStatusOk();
        assertThat(mvc.get().uri(TPP_PAYMENTS + "/" + authorised).header(HttpHeaders.AUTHORIZATION, tppToken()))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("TRANSFER_SERVICE_UNAVAILABLE");
    }

    @Test
    void customer_rejects_andOthersSeeNothing() {
        String id = id(requestPayment("key-1", body(consent.id().value(), "125.50")));

        assertThat(customer(mvc.get(), CUSTOMER_PAYMENTS + "/" + id, TestTokens.OTHER_CUSTOMER))
                .hasStatus(HttpStatus.NOT_FOUND).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("PAYMENT_NOT_FOUND");
        assertThat(mvc.get().uri(TPP_PAYMENTS + "/" + id).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.tpp(TestTokens.OTHER_TPP)))).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(customer(mvc.post(), CUSTOMER_PAYMENTS + "/" + id + "/rejection", TestTokens.CUSTOMER))
                .hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("REJECTED");
        assertThat(customer(mvc.post(), CUSTOMER_PAYMENTS + "/" + id + "/authorisation", TestTokens.CUSTOMER))
                .hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("PAYMENT_STATE_CONFLICT");
        assertThat(transfers.requests()).isEmpty();
    }

    @Test
    void eachSide_callsOnlyItsOwnEndpoints() {
        String id = id(requestPayment("key-1", body(consent.id().value(), "125.50")));

        assertThat(customer(mvc.get(), TPP_PAYMENTS + "/" + id, TestTokens.CUSTOMER)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri(CUSTOMER_PAYMENTS + "/" + id + "/authorisation")
                .header(HttpHeaders.AUTHORIZATION, tppToken())).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(CUSTOMER_PAYMENTS).header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.staff()))).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void customerToken_withAnUnusableSubject_isRefused() {
        String token = TestTokens.forSubject("not a user id").customerId(TestTokens.CUSTOMER.toString()).sign();

        assertThat(mvc.get().uri(CUSTOMER_PAYMENTS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private Consent authorisedConsent(Set<ConsentScope> scopes) {
        Consent received = Consent.receive(ConsentId.newId(), ConsentRequest.of(new CustomerId(TestTokens.CUSTOMER),
                new TppClientId(TestTokens.TPP), scopes, List.of(new AccountId(debtor)),
                clock.instant().plus(Duration.ofDays(30))), new ConsentRules(Duration.ofMinutes(15),
                Duration.ofDays(90)), clock.instant());
        received.authorise(clock.instant());
        consents.add(received);
        return received;
    }

    private MvcTestResult requestPayment(String key, String body) {
        return mvc.post().uri(TPP_PAYMENTS).header(HttpHeaders.AUTHORIZATION, tppToken()).header(IDEMPOTENCY_KEY, key)
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private static String tppToken() {
        return TestTokens.bearer(TestTokens.tpp(TestTokens.TPP));
    }

    private static MvcTestResult customer(MockMvcTester.MockMvcRequestBuilder request, String path, UUID customer) {
        return request.uri(path).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.customer(customer)))
                .exchange();
    }

    private String body(UUID consentId, String amount) {
        return """
                {"consentId": "%s", "debtorAccountId": "%s", "creditorIban": "%s", "creditorName": "Sentetik Alıcı",
                 "amount": {"amount": "%s", "currency": "TRY"}}
                """.formatted(consentId, debtor, creditorIban, amount);
    }

    private static String id(MvcTestResult result) {
        return result.getResponse().getHeader(HttpHeaders.LOCATION).substring(TPP_PAYMENTS.length() + 1);
    }
}
