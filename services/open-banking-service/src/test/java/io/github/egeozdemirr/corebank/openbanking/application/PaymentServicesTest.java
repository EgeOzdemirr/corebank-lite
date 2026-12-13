package io.github.egeozdemirr.corebank.openbanking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentInitiated;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentNotFoundException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentNotValidException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentScopeMissingException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.IdempotencyKeyReusedException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentAccountNotAvailableException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentNotFoundException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentStateTransitionException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Creditor;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CustomerUserId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentIdempotencyKey;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import io.github.egeozdemirr.corebank.openbanking.support.FakeAccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.support.FakeTransferInitiation;
import io.github.egeozdemirr.corebank.openbanking.support.InMemoryConsents;
import io.github.egeozdemirr.corebank.openbanking.support.InMemoryPayments;
import io.github.egeozdemirr.corebank.openbanking.support.MutableClock;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingConsentEvents;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingConsentEvents.Published;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingPaymentEvents;
import io.github.egeozdemirr.corebank.openbanking.support.TestPayments;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The payment use cases over in-memory ports (ADR-0026): what a third party may initiate, what the customer's
 * authorisation checks before transfer-service is asked, how each of its answers is stored, and the job's expiry and
 * recovery.
 */
class PaymentServicesTest {

    private static final Instant START = Instant.parse("2026-12-10T09:00:00Z");
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final Duration RECOVERY_AFTER = Duration.ofMinutes(1);
    private static final TppClientId TPP = new TppClientId("synthetic-tpp");
    private static final TppClientId OTHER_TPP = new TppClientId("other-tpp");
    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("c1000000-0000-4000-8000-000000000001"));
    private static final CustomerId OTHER_CUSTOMER =
            new CustomerId(UUID.fromString("c1000000-0000-4000-8000-000000000002"));
    private static final CustomerLogin LOGIN = new CustomerLogin(CUSTOMER, new CustomerUserId("customer-login"));
    private static final Actor CUSTOMER_ACTOR = Actor.customer(CUSTOMER);

    private final MutableClock clock = new MutableClock(START);
    private final InMemoryConsents consents = new InMemoryConsents();
    private final InMemoryPayments payments = new InMemoryPayments();
    private final RecordingPaymentEvents events = new RecordingPaymentEvents();
    private final FakeAccountDirectory accounts = new FakeAccountDirectory();
    private final FakeTransferInitiation transfers = new FakeTransferInitiation();
    private final PaymentRules rules = new PaymentRules(WINDOW, RECOVERY_AFTER);
    private final ConsentQueryService consentQueries = new ConsentQueryService(consents);
    private final PaymentQueryService queries = new PaymentQueryService(payments);
    private final PaymentRecorder recorder = new PaymentRecorder(payments, payments, events);
    private final PaymentTransferStep paymentTransfers = new PaymentTransferStep(transfers, recorder, payments, clock);
    private final RequestPaymentService requests =
            new RequestPaymentService(consentQueries, payments, recorder, rules, clock);
    private final PaymentAnswerService answers =
            new PaymentAnswerService(queries, consentQueries, accounts, recorder, paymentTransfers, clock);
    private final PaymentStatusService statuses = new PaymentStatusService(queries, transfers);
    private final ExpirePaymentsService expiry = new ExpirePaymentsService(queries, recorder, clock);
    private final RecoverPaymentTransfersService recovery =
            new RecoverPaymentTransfersService(queries, payments, paymentTransfers, rules, clock);

    private final AccountId debtor = new AccountId(UUID.randomUUID());
    private final AccountId otherAccount = new AccountId(UUID.randomUUID());
    private Consent consent;

    @BeforeEach
    void customerAuthorisedAPaymentConsentForTwoOpenAccounts() {
        accounts.open(debtor, CUSTOMER);
        accounts.open(otherAccount, CUSTOMER);
        consent = authorisedConsent(TPP, Set.of(ConsentScope.PAYMENT_INITIATION), List.of(debtor, otherAccount));
    }

    @Test
    void request_isReceivedForTheConsentsCustomer_withoutAnEvent_andWithoutAskingTransferService() {
        PaymentReceipt receipt = requests.request(command("key-1", debtor, TestPayments.creditor()));

        Payment payment = receipt.payment();
        assertThat(receipt.created()).isTrue();
        assertThat(payment.status()).isEqualTo(PaymentStatus.RECEIVED);
        assertThat(payment.request().customerId()).isEqualTo(CUSTOMER);
        assertThat(payment.authorisationDeadline()).isEqualTo(START.plus(WINDOW));
        assertThat(events.published()).isEmpty();
        assertThat(transfers.requests()).isEmpty();
    }

    @Test
    void repeatedRequest_withTheSameKey_returnsTheSamePayment_evenAfterItEnded() {
        RequestPaymentCommand command = command("key-1", debtor, TestPayments.creditor());
        Payment first = requests.request(command).payment();

        PaymentReceipt again = requests.request(command);
        answers.reject(first.id(), CUSTOMER);
        PaymentReceipt afterRejection = requests.request(command);

        assertThat(again.created()).isFalse();
        assertThat(again.payment().id()).isEqualTo(first.id());
        assertThat(afterRejection.payment().status()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(queries.listForCustomer(CUSTOMER)).hasSize(1);
    }

    @Test
    void sameKey_forAnotherPayment_isRefused_butAnotherThirdPartyHasItsOwnKeys() {
        requests.request(command("key-1", debtor, TestPayments.creditor()));
        Consent othersConsent = authorisedConsent(OTHER_TPP, Set.of(ConsentScope.PAYMENT_INITIATION), List.of(debtor));

        assertThatThrownBy(() -> requests.request(command("key-1", debtor, TestPayments.creditor())))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(requests.request(new RequestPaymentCommand(OTHER_TPP, new PaymentIdempotencyKey("key-1"),
                othersConsent.id(), debtor, TestPayments.creditor(), TestPayments.amount("10.00"))).created())
                .isTrue();
    }

    @Test
    void request_needsTheThirdPartysOwnAuthorisedConsentWithThePaymentScope_coveringTheAccount() {
        Consent informationOnly =
                authorisedConsent(TPP, Set.of(ConsentScope.ACCOUNT_INFORMATION), List.of(debtor));
        Consent othersConsent = authorisedConsent(OTHER_TPP, Set.of(ConsentScope.PAYMENT_INITIATION), List.of(debtor));
        AccountId notCovered = new AccountId(UUID.randomUUID());

        assertThatThrownBy(() -> requests.request(commandUnder(informationOnly.id(), "key-1", debtor)))
                .isInstanceOf(ConsentScopeMissingException.class);
        assertThatThrownBy(() -> requests.request(commandUnder(othersConsent.id(), "key-2", debtor)))
                .isInstanceOf(ConsentNotFoundException.class);
        assertThatThrownBy(() -> requests.request(command("key-3", notCovered, TestPayments.creditor())))
                .isInstanceOf(PaymentAccountNotAvailableException.class);
        consentRecorder().revoke(consent.id(), CUSTOMER, clock.instant());
        assertThatThrownBy(() -> requests.request(command("key-4", debtor, TestPayments.creditor())))
                .isInstanceOf(ConsentNotValidException.class);
        assertThat(queries.listForCustomer(CUSTOMER)).isEmpty();
    }

    @Test
    void payment_isInvisibleToOtherThirdPartiesAndCustomers() {
        Payment payment = requestPayment();

        assertThatThrownBy(() -> queries.getForTpp(payment.id(), OTHER_TPP))
                .isInstanceOf(PaymentNotFoundException.class);
        assertThatThrownBy(() -> queries.getForCustomer(payment.id(), OTHER_CUSTOMER))
                .isInstanceOf(PaymentNotFoundException.class);
        assertThatThrownBy(() -> answers.authorise(payment.id(),
                new CustomerLogin(OTHER_CUSTOMER, new CustomerUserId("other-login"))))
                .isInstanceOf(PaymentNotFoundException.class);
        assertThatThrownBy(() -> answers.reject(payment.id(), OTHER_CUSTOMER))
                .isInstanceOf(PaymentNotFoundException.class);
        assertThat(queries.getForCustomer(payment.id(), CUSTOMER).progress().creditor()).isPresent();
    }

    @Test
    void authorisation_asksTransferServiceAsTheLogin_andInitiatesThePayment() {
        Payment payment = requestPayment();
        clock.advance(Duration.ofMinutes(1));

        Payment authorised = answers.authorise(payment.id(), LOGIN);

        TransferId transfer = transfers.transferOf(payment.id()).orElseThrow();
        assertThat(authorised.status()).isEqualTo(PaymentStatus.AUTHORISED);
        assertThat(authorised.progress().transferId()).contains(transfer);
        assertThat(authorised.progress().creditor()).as("the transfer keeps the payee").isEmpty();
        assertThat(transfers.requests()).singleElement().satisfies(sent -> {
            assertThat(sent.progress().authorisedBy()).contains(LOGIN.user());
            assertThat(sent.progress().creditor()).isEqualTo(payment.progress().creditor());
        });
        assertThat(events.published()).containsExactly(new Published(
                new PaymentInitiated(payment.id(), payment.request(), transfer, clock.instant()), CUSTOMER_ACTOR));
        assertThat(statuses.getForTpp(payment.id(), TPP).transferState())
                .hasValueSatisfying(state -> assertThat(state.status()).isEqualTo(TransferStatus.POSTED));
    }

    @Test
    void refusal_byTransferService_failsThePaymentWithItsCode() {
        Payment payment = requestPayment();
        transfers.refuseWith("DAILY_LIMIT_EXCEEDED");

        Payment failed = answers.authorise(payment.id(), LOGIN);

        assertThat(failed.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(failed.progress().failureReason()).contains(new FailureReason("DAILY_LIMIT_EXCEEDED"));
        assertThat(failed.progress().creditor()).isEmpty();
        assertThat(events.published()).singleElement().satisfies(published -> {
            assertThat(published.actor()).isEqualTo(CUSTOMER_ACTOR);
            assertThat(((PaymentClosed) published.event()).previousStatus()).isEqualTo(PaymentStatus.AUTHORISING);
        });
        assertThat(statuses.getForTpp(payment.id(), TPP).transferState()).isEmpty();
    }

    @Test
    void unknownOutcome_leavesThePaymentAuthorising_andTheRecoveryFinishesItWithTheSameTransfer() {
        Payment payment = requestPayment();
        transfers.createButLoseAnswers();

        Payment authorising = answers.authorise(payment.id(), LOGIN);

        assertThat(authorising.status()).isEqualTo(PaymentStatus.AUTHORISING);
        assertThat(authorising.progress().creditor()).as("kept for the next call").isPresent();
        assertThat(events.published()).isEmpty();

        assertThat(recovery.recover(10)).as("not before recovery-after")
                .isEqualTo(new RecoverPaymentTransfersService.RecoveryRun(0, 0));
        clock.advance(RECOVERY_AFTER);
        assertThat(recovery.recover(10)).as("transfer-service still does not answer")
                .isEqualTo(new RecoverPaymentTransfersService.RecoveryRun(0, 1));
        transfers.answerAgain();
        assertThat(recovery.recover(10)).isEqualTo(new RecoverPaymentTransfersService.RecoveryRun(1, 0));

        Payment recovered = queries.getForCustomer(payment.id(), CUSTOMER);
        assertThat(recovered.status()).isEqualTo(PaymentStatus.AUTHORISED);
        assertThat(recovered.progress().transferId()).isEqualTo(transfers.transferOf(payment.id()));
        assertThat(transfers.requests()).hasSize(3).allSatisfy(sent -> assertThat(sent.id()).isEqualTo(payment.id()));
        assertThat(events.published()).singleElement()
                .satisfies(published -> assertThat(published.actor()).isEqualTo(ConsentRecorder.EXPIRY_ACTOR));
    }

    @Test
    void authorisation_checksTheAccountWithAccountService() {
        Payment payment = requestPayment();
        accounts.closed(debtor, CUSTOMER);

        assertThatThrownBy(() -> answers.authorise(payment.id(), LOGIN))
                .isInstanceOf(PaymentAccountNotAvailableException.class);
        accounts.open(debtor, OTHER_CUSTOMER);
        assertThatThrownBy(() -> answers.authorise(payment.id(), LOGIN))
                .isInstanceOf(PaymentAccountNotAvailableException.class);

        assertThat(queries.getForCustomer(payment.id(), CUSTOMER).status()).isEqualTo(PaymentStatus.RECEIVED);
        assertThat(transfers.requests()).isEmpty();
    }

    @Test
    void authorisation_needsTheConsentStillValid_andTheWindowOpen() {
        Payment revokedUnder = requestPayment();
        consentRecorder().revoke(consent.id(), CUSTOMER, clock.instant());

        assertThatThrownBy(() -> answers.authorise(revokedUnder.id(), LOGIN))
                .isInstanceOf(ConsentNotValidException.class);

        consent = authorisedConsent(TPP, Set.of(ConsentScope.PAYMENT_INITIATION), List.of(debtor));
        Payment late = requestPayment();
        clock.advance(WINDOW);
        assertThatThrownBy(() -> answers.authorise(late.id(), LOGIN))
                .isInstanceOf(PaymentStateTransitionException.class);
        assertThat(transfers.requests()).isEmpty();
    }

    @Test
    void rejection_closesThePayment_andAnyLaterAnswerIsRefused() {
        Payment payment = requestPayment();

        Payment rejected = answers.reject(payment.id(), CUSTOMER);

        assertThat(rejected.status()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(rejected.progress().creditor()).isEmpty();
        assertThat(events.published()).singleElement()
                .satisfies(published -> assertThat(published.actor()).isEqualTo(CUSTOMER_ACTOR));
        assertThatThrownBy(() -> answers.authorise(payment.id(), LOGIN))
                .isInstanceOf(PaymentStateTransitionException.class);
        assertThat(transfers.requests()).as("a rejected payment creates no transfer").isEmpty();
    }

    @Test
    void expiry_closesOnlyUnansweredPaymentsPastTheirWindow_asTheJob() {
        Payment unanswered = requestPayment();
        Payment answered = requestPayment();
        answers.authorise(answered.id(), LOGIN);
        events.clear();

        assertThat(expiry.expireDue(10)).isEqualTo(new ExpiryRun(0, 0));
        clock.advance(WINDOW);
        assertThat(expiry.expireDue(1)).isEqualTo(new ExpiryRun(1, 0));

        assertThat(queries.getForCustomer(unanswered.id(), CUSTOMER).status()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(queries.getForCustomer(answered.id(), CUSTOMER).status()).isEqualTo(PaymentStatus.AUTHORISED);
        assertThat(events.published()).singleElement()
                .satisfies(published -> assertThat(published.actor()).isEqualTo(ConsentRecorder.EXPIRY_ACTOR));
        assertThatThrownBy(() -> expiry.expireDue(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void expiry_ofAPaymentChangedWhileStoring_isCountedAndLeftForTheNextRun() {
        Payment payment = requestPayment();
        clock.advance(WINDOW);
        InMemoryPayments racing = new InMemoryPayments() {
            @Override
            public void update(Payment changed) {
                changeBehindTheReader(changed.id());
                super.update(changed);
            }
        };
        racing.addUnlessKeyUsed(payments.findById(payment.id()).orElseThrow());
        ExpirePaymentsService racingExpiry = new ExpirePaymentsService(new PaymentQueryService(racing),
                new PaymentRecorder(racing, racing, events), clock);

        assertThat(racingExpiry.expireDue(10)).isEqualTo(new ExpiryRun(0, 1));
        assertThat(events.published()).isEmpty();
    }

    @Test
    void outcome_storedMeanwhileByTheOtherPath_isNotStoredTwice() {
        Payment payment = requestPayment();
        Payment authorising = recorder.startAuthorisation(payment.id(), LOGIN, clock.instant());
        TransferId transfer = new TransferId(UUID.randomUUID());
        recorder.recordOutcome(payment.id(), new TransferOutcome.Created(transfer), CUSTOMER_ACTOR, clock.instant());

        Payment again = recorder.recordOutcome(payment.id(),
                new TransferOutcome.Refused(new FailureReason("DAILY_LIMIT_EXCEEDED")), CUSTOMER_ACTOR,
                clock.instant());
        Payment raced = paymentTransfers.requestTransfer(authorising, CUSTOMER_ACTOR);

        assertThat(again.status()).isEqualTo(PaymentStatus.AUTHORISED);
        assertThat(raced.progress().transferId()).contains(transfer);
        assertThat(events.published()).hasSize(1);
    }

    @Test
    void statusRead_failsWhileTransferServiceIsDown() {
        Payment payment = requestPayment();
        answers.authorise(payment.id(), LOGIN);
        transfers.loseAnswers();

        assertThatThrownBy(() -> statuses.getForTpp(payment.id(), TPP))
                .isInstanceOf(TransferServiceUnavailableException.class);
    }

    private Payment requestPayment() {
        return requests.request(command("key-" + UUID.randomUUID(), debtor, TestPayments.creditor())).payment();
    }

    private RequestPaymentCommand command(String key, AccountId account, Creditor creditor) {
        return new RequestPaymentCommand(TPP, new PaymentIdempotencyKey(key), consent.id(), account, creditor,
                TestPayments.amount("125.50"));
    }

    private RequestPaymentCommand commandUnder(ConsentId consentId, String key, AccountId account) {
        return new RequestPaymentCommand(TPP, new PaymentIdempotencyKey(key), consentId, account,
                TestPayments.creditor(), TestPayments.amount("125.50"));
    }

    private Consent authorisedConsent(TppClientId tpp, Set<ConsentScope> scopes, List<AccountId> covered) {
        Consent received = Consent.receive(ConsentId.newId(), ConsentRequest.of(CUSTOMER, tpp, scopes, covered,
                clock.instant().plus(Duration.ofDays(30))), new ConsentRules(WINDOW, Duration.ofDays(90)),
                clock.instant());
        received.authorise(clock.instant());
        consents.add(received);
        return received;
    }

    private ConsentRecorder consentRecorder() {
        return new ConsentRecorder(consents, consents, new RecordingConsentEvents());
    }
}
