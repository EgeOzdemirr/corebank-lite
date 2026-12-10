package io.github.egeozdemirr.corebank.transfer.api.grpc;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.POLICY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.InitiatePaymentRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentAmount;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransfer;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransferStatus;
import io.github.egeozdemirr.corebank.transfer.application.InitiatePaymentCommand;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.FailureReason;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.InitiatingClient;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentInitiationGrpcMapperTest {

    private static final InitiatingClient RELAY = new InitiatingClient("open-banking-service");

    @Test
    void request_becomesTheCommandOfTheCallingRelay() {
        UUID paymentId = UUID.randomUUID();
        UUID debtor = UUID.randomUUID();

        InitiatePaymentCommand command = PaymentInitiationGrpcMapper.toCommand(request(paymentId, debtor, "12.50"),
                RELAY);

        assertThat(command.paymentId().value()).isEqualTo(paymentId);
        assertThat(command.customerUser().value()).isEqualTo("customer-user-1");
        assertThat(command.customerId().value()).isEqualTo(TestTokens.CUSTOMER);
        assertThat(command.debtorAccountId().value()).isEqualTo(debtor);
        assertThat(command.creditorIban().value()).isEqualTo(TestTransfers.TARGET_IBAN);
        assertThat(command.amount()).isEqualTo(TestTransfers.money("12.50"));
        assertThat(command.initiatedBy()).isEqualTo(RELAY);
    }

    @Test
    void unreadableFields_areInvalidRequests() {
        InitiatePaymentRequest valid = request(UUID.randomUUID(), UUID.randomUUID(), "12.50");
        InitiatePaymentRequest badPaymentId = valid.toBuilder().setPaymentId("x").build();
        InitiatePaymentRequest badAmount = valid.toBuilder()
                .setAmount(PaymentAmount.newBuilder().setAmount("12.5").setCurrency("TRY")).build();

        assertThatThrownBy(() -> PaymentInitiationGrpcMapper.toCommand(badPaymentId, RELAY))
                .isInstanceOf(InvalidGrpcRequestException.class);
        assertThatThrownBy(() -> PaymentInitiationGrpcMapper.toCommand(badAmount, RELAY))
                .isInstanceOf(InvalidGrpcRequestException.class);
        assertThatThrownBy(() -> PaymentInitiationGrpcMapper.transferId("not-a-uuid"))
                .isInstanceOf(InvalidGrpcRequestException.class);
    }

    @Test
    void transfer_becomesItsIdStatusAndFailureCode() {
        Transfer pending = Transfer.request(TransferId.newId(), order("75000.00"), POLICY, NOW);
        Transfer failed = Transfer.request(TransferId.newId(), order("10.00"), POLICY, NOW);
        failed.markFailed(new FailureReason("INSUFFICIENT_FUNDS"), NOW.plusSeconds(1));

        PaymentTransfer pendingMessage = PaymentInitiationGrpcMapper.toMessage(pending);
        PaymentTransfer failedMessage = PaymentInitiationGrpcMapper.toMessage(failed);

        assertThat(pendingMessage.getTransferId()).isEqualTo(pending.id().value().toString());
        assertThat(pendingMessage.getStatus())
                .isEqualTo(PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_PENDING_APPROVAL);
        assertThat(pendingMessage.getFailureReason()).isEmpty();
        assertThat(failedMessage.getStatus()).isEqualTo(PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_FAILED);
        assertThat(failedMessage.getFailureReason()).isEqualTo("INSUFFICIENT_FUNDS");
    }

    /** Every status of a transfer has its own value in the contract; none falls back to UNSPECIFIED. */
    @Test
    void everyTransferStatus_hasAMessageStatus() {
        assertThat(Arrays.stream(TransferStatus.values()).map(status -> "PAYMENT_TRANSFER_STATUS_" + status.name()))
                .allSatisfy(name -> assertThat(PaymentTransferStatus.valueOf(name)).isNotNull());
    }

    private static InitiatePaymentRequest request(UUID paymentId, UUID debtor, String amount) {
        return InitiatePaymentRequest.newBuilder()
                .setPaymentId(paymentId.toString())
                .setCustomerUserId("customer-user-1")
                .setCustomerId(TestTokens.CUSTOMER.toString())
                .setDebtorAccountId(debtor.toString())
                .setCreditorIban(TestTransfers.TARGET_IBAN)
                .setCreditorName(TestTransfers.BENEFICIARY_NAME)
                .setAmount(PaymentAmount.newBuilder().setAmount(amount).setCurrency("TRY"))
                .build();
    }
}
