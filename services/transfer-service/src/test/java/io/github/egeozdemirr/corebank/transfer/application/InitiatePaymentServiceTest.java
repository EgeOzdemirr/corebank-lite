package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.domain.account.AccountReference;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.exception.DailyLimitExceededException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.PaymentIdConflictException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.SourceAccountNotOwnedException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.BeneficiaryName;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.InitiatingClient;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferOrder;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Payments relayed by open-banking-service become ordinary transfers of the customer (ADR-0026). */
class InitiatePaymentServiceTest {

    private static final InitiatingClient OPEN_BANKING = new InitiatingClient("open-banking-service");
    private static final UserId CUSTOMER_USER = new UserId("customer-user-1");

    private final TransferServicesFixture fixture = new TransferServicesFixture();

    @Test
    void payment_becomesTheCustomersOpenBankingTransfer_withTheRelayRecorded() {
        Transfer transfer = fixture.paymentService.initiate(payment(newPaymentId(), "100.00"));

        TransferOrder order = transfer.order();
        assertThat(transfer.status()).isEqualTo(TransferStatus.POSTED);
        assertThat(order.channel()).isEqualTo(TransferChannel.OPEN_BANKING);
        assertThat(order.maker()).isEqualTo(CUSTOMER_USER);
        assertThat(order.initiatingClient()).contains(OPEN_BANKING);
        assertThat(fixture.store.stored(transfer.id()).order().initiatingClient()).contains(OPEN_BANKING);
        assertThat(fixture.actorContext.users()).as("the customer acted, not the relay").containsExactly(CUSTOMER_USER);
    }

    @Test
    void paymentAboveTheThreshold_waitsForACheckerLikeAnyTransfer() {
        Transfer transfer = fixture.paymentService.initiate(payment(newPaymentId(), "50000.01"));

        assertThat(transfer.status()).isEqualTo(TransferStatus.PENDING_APPROVAL);
        assertThat(fixture.ledger.calls()).isEmpty();
    }

    /** transfer-service checks the debtor account itself; it does not take open-banking-service's word for it. */
    @Test
    void debtorAccountOfAnotherCustomer_isRefusedBeforeAnythingIsRecorded() {
        AccountReference foreign = TestTransfers.account("TR269999900000000000000003", TestTransfers.TRY);
        fixture.accounts.add(foreign, new CustomerId(TestTokens.OTHER_CUSTOMER), true);

        assertThatThrownBy(() -> fixture.paymentService.initiate(paymentFrom(foreign, newPaymentId(), "10.00")))
                .isInstanceOf(SourceAccountNotOwnedException.class);
        assertThat(fixture.store.storedCount()).isZero();
        assertThat(fixture.store.publishedEvents()).isEmpty();
    }

    @Test
    void limits_applyAsToAnyTransfer() {
        fixture.paymentService.initiate(payment(newPaymentId(), "100000.00"));
        fixture.paymentService.initiate(payment(newPaymentId(), "100000.00"));

        assertThatThrownBy(() -> fixture.paymentService.initiate(payment(newPaymentId(), "50000.01")))
                .isInstanceOf(DailyLimitExceededException.class);
        assertThat(fixture.store.storedCount()).isEqualTo(2);
    }

    /** The first call may have used up the daily limit itself; asking again must still find its transfer. */
    @Test
    void sameCallAgain_returnsTheFirstTransfer_evenWhenItUsedUpTheLimit() {
        PaymentId paymentId = newPaymentId();
        fixture.paymentService.initiate(payment(newPaymentId(), "100000.00"));
        fixture.paymentService.initiate(payment(newPaymentId(), "100000.00"));
        Transfer first = fixture.paymentService.initiate(payment(paymentId, "50000.00"));

        Transfer again = fixture.paymentService.initiate(payment(paymentId, "50000.00"));

        assertThat(again.id()).isEqualTo(first.id());
        assertThat(fixture.store.storedCount()).isEqualTo(3);
        assertThat(fixture.usedToday()).isEqualTo(money("250000.00"));
    }

    @Test
    void samePaymentIdForADifferentPayment_isAConflict_andCreatesNothing() {
        PaymentId paymentId = newPaymentId();
        fixture.paymentService.initiate(payment(paymentId, "10.00"));

        assertThatThrownBy(() -> fixture.paymentService.initiate(payment(paymentId, "10.01")))
                .isInstanceOf(PaymentIdConflictException.class);
        assertThat(fixture.store.storedCount()).isEqualTo(1);
    }

    @Test
    void paymentTransfer_isVisibleOnlyToTheServiceThatInitiatedIt() {
        Transfer relayed = fixture.paymentService.initiate(payment(newPaymentId(), "10.00"));
        Transfer direct = fixture.createService.create(fixture.command("10.00"));
        InitiatingClient otherService = new InitiatingClient("another-service");

        assertThat(fixture.paymentService.getPaymentTransfer(relayed.id(), OPEN_BANKING).id()).isEqualTo(relayed.id());
        assertThatThrownBy(() -> fixture.paymentService.getPaymentTransfer(relayed.id(), otherService))
                .isInstanceOf(TransferNotFoundException.class);
        assertThatThrownBy(() -> fixture.paymentService.getPaymentTransfer(direct.id(), OPEN_BANKING))
                .isInstanceOf(TransferNotFoundException.class);
    }

    @Test
    void directTransfer_hasNoInitiatingClient() {
        Transfer direct = fixture.createService.create(fixture.command("10.00"));

        assertThat(direct.order().initiatingClient()).isEqualTo(Optional.empty());
    }

    private static PaymentId newPaymentId() {
        return new PaymentId(UUID.randomUUID());
    }

    private InitiatePaymentCommand payment(PaymentId paymentId, String amount) {
        return paymentFrom(fixture.source, paymentId, amount);
    }

    private InitiatePaymentCommand paymentFrom(AccountReference debtor, PaymentId paymentId, String amount) {
        Money money = money(amount);
        return new InitiatePaymentCommand(paymentId, CUSTOMER_USER, TestTransfers.CUSTOMER, debtor.accountId(),
                fixture.target.iban(), new BeneficiaryName(TestTransfers.BENEFICIARY_NAME), money, OPEN_BANKING);
    }
}
