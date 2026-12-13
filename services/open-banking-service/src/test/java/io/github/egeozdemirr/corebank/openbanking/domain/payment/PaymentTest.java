package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentInitiated;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentStateTransitionException;
import io.github.egeozdemirr.corebank.openbanking.support.TestPayments;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A payment's life: one answer of the customer, one of transfer-service, and the payee kept only while open. */
class PaymentTest {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final TppClientId TPP = new TppClientId("synthetic-tpp");
    private static final CustomerId CUSTOMER = new CustomerId(UUID.randomUUID());
    private static final CustomerUserId LOGIN = new CustomerUserId("customer-login");
    private static final TransferId TRANSFER = new TransferId(UUID.randomUUID());
    private static final FailureReason DAILY_LIMIT = new FailureReason("DAILY_LIMIT_EXCEEDED");

    private final PaymentRequest request = TestPayments.request(TPP, new ConsentId(UUID.randomUUID()), CUSTOMER,
            new AccountId(UUID.randomUUID()));
    private final Payment payment = TestPayments.received(request, NOW);

    @Test
    void receivedPayment_waitsForTheCustomerUntilTheEndOfTheWindow() {
        assertThat(payment.status()).isEqualTo(PaymentStatus.RECEIVED);
        assertThat(payment.authorisationDeadline()).isEqualTo(NOW.plus(TestPayments.WINDOW));
        assertThat(payment.progress().creditor()).isPresent();
        assertThat(payment.progress().authorisedBy()).isEmpty();
        assertThat(payment.belongsTo(CUSTOMER)).isTrue();
        assertThat(payment.belongsTo(new CustomerId(UUID.randomUUID()))).isFalse();
        assertThat(payment.wasRequestedBy(TPP)).isTrue();
        assertThat(payment.wasRequestedBy(new TppClientId("other-tpp"))).isFalse();
    }

    @Test
    void authorisation_namesTheLogin_andKeepsThePayeeForTransferService() {
        payment.startAuthorisation(LOGIN, NOW.plusSeconds(1));

        assertThat(payment.status()).isEqualTo(PaymentStatus.AUTHORISING);
        assertThat(payment.progress().authorisedBy()).contains(LOGIN);
        assertThat(payment.progress().creditor()).as("transfer-service may be asked again").isPresent();
    }

    @Test
    void authorisation_afterTheWindow_isRefused() {
        Instant deadline = payment.authorisationDeadline();

        assertThatThrownBy(() -> payment.startAuthorisation(LOGIN, deadline))
                .isInstanceOf(PaymentStateTransitionException.class)
                .hasMessageContaining("authorisation window has passed");
        assertThat(payment.status()).isEqualTo(PaymentStatus.RECEIVED);
    }

    @Test
    void secondAnswer_isRefused() {
        payment.startAuthorisation(LOGIN, NOW);

        assertThatThrownBy(() -> payment.startAuthorisation(LOGIN, NOW))
                .isInstanceOf(PaymentStateTransitionException.class);
        assertThatThrownBy(() -> payment.reject(NOW)).isInstanceOf(PaymentStateTransitionException.class);
    }

    @Test
    void completion_recordsTheTransfer_erasesThePayee_andIsInitiated() {
        payment.startAuthorisation(LOGIN, NOW);

        PaymentInitiated initiated = payment.complete(TRANSFER, NOW.plusSeconds(2));

        assertThat(payment.status()).isEqualTo(PaymentStatus.AUTHORISED);
        assertThat(payment.progress().transferId()).contains(TRANSFER);
        assertThat(payment.progress().creditor()).isEmpty();
        assertThat(payment.progress().authorisedBy()).contains(LOGIN);
        assertThat(initiated).isEqualTo(new PaymentInitiated(payment.id(), request, TRANSFER, NOW.plusSeconds(2)));
    }

    @Test
    void failure_keepsTransferServicesCode_andErasesThePayee() {
        payment.startAuthorisation(LOGIN, NOW);

        PaymentClosed closed = payment.fail(DAILY_LIMIT, NOW.plusSeconds(2));

        assertThat(payment.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.progress().failureReason()).contains(DAILY_LIMIT);
        assertThat(payment.progress().creditor()).isEmpty();
        assertThat(closed.reason()).isEqualTo(PaymentStatus.FAILED);
        assertThat(closed.failure()).contains(DAILY_LIMIT);
        assertThat(closed.previousStatus()).isEqualTo(PaymentStatus.AUTHORISING);
    }

    @Test
    void completionOrFailure_withoutAuthorisation_isRefused() {
        assertThatThrownBy(() -> payment.complete(TRANSFER, NOW)).isInstanceOf(PaymentStateTransitionException.class);
        assertThatThrownBy(() -> payment.fail(DAILY_LIMIT, NOW))
                .isInstanceOf(PaymentStateTransitionException.class);
    }

    @Test
    void rejection_closesWithoutATransfer_andErasesThePayee() {
        PaymentClosed closed = payment.reject(NOW.plusSeconds(1));

        assertThat(payment.status()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(payment.progress().creditor()).isEmpty();
        assertThat(closed.failure()).isEmpty();
        assertThat(closed.previousStatus()).isEqualTo(PaymentStatus.RECEIVED);
    }

    @Test
    void expiry_onlyOnceTheWindowHasPassed() {
        Instant beforeDeadline = payment.authorisationDeadline().minusMillis(1);
        assertThat(payment.isDueToExpire(beforeDeadline)).isFalse();
        assertThatThrownBy(() -> payment.expire(beforeDeadline))
                .isInstanceOf(PaymentStateTransitionException.class);

        PaymentClosed closed = payment.expire(payment.authorisationDeadline());

        assertThat(payment.status()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(payment.progress().creditor()).isEmpty();
        assertThat(closed.reason()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(payment.isDueToExpire(NOW.plus(Duration.ofDays(1)))).isFalse();
    }

    @Test
    void repeatedRequest_isTheSamePayment_onlyWithTheSameRequestAndPayee() {
        Creditor payee = payment.progress().creditor().orElseThrow();
        PaymentRequest otherAmount = new PaymentRequest(TPP, request.idempotencyKey(), request.consentId(),
                CUSTOMER, request.debtorAccountId(), TestPayments.amount("1.00"));

        assertThat(payment.isRequestFor(request, payee)).isTrue();
        assertThat(payment.isRequestFor(request, TestPayments.creditor())).isFalse();
        assertThat(payment.isRequestFor(otherAmount, payee)).isFalse();

        payment.reject(NOW);
        assertThat(payment.isRequestFor(request, TestPayments.creditor()))
                .as("the payee is erased; the request alone decides").isTrue();
    }
}
