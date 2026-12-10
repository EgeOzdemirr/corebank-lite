package io.github.egeozdemirr.corebank.transfer.api.grpc;

import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.InitiatePaymentRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentAmount;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransfer;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransferStatus;
import io.github.egeozdemirr.corebank.transfer.application.InitiatePaymentCommand;
import io.github.egeozdemirr.corebank.transfer.application.PaymentId;
import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.identity.Iban;
import io.github.egeozdemirr.corebank.transfer.domain.money.Currencies;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.BeneficiaryName;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.InitiatingClient;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferSnapshot;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.regex.Pattern;

/** Translates the payment initiation messages (ADR-0026) to commands and transfers back to messages. */
final class PaymentInitiationGrpcMapper {

    /** Exactly two fraction digits, as everywhere money crosses a service boundary (ADR-0004). */
    private static final Pattern AMOUNT_FORMAT = Pattern.compile("^(0|[1-9][0-9]{0,16})\\.[0-9]{2}$");
    private static final String NO_FAILURE = "";

    private PaymentInitiationGrpcMapper() {
    }

    static InitiatePaymentCommand toCommand(InitiatePaymentRequest request, InitiatingClient caller) {
        return new InitiatePaymentCommand(
                new PaymentId(uuid(request.getPaymentId(), "payment_id")),
                new UserId(request.getCustomerUserId()),
                new CustomerId(uuid(request.getCustomerId(), "customer_id")),
                new AccountId(uuid(request.getDebtorAccountId(), "debtor_account_id")),
                Iban.parse(request.getCreditorIban()),
                new BeneficiaryName(request.getCreditorName()),
                money(request.getAmount()),
                caller);
    }

    static TransferId transferId(String value) {
        return new TransferId(uuid(value, "transfer_id"));
    }

    static PaymentTransfer toMessage(Transfer transfer) {
        TransferSnapshot state = transfer.snapshot();
        return PaymentTransfer.newBuilder()
                .setTransferId(transfer.id().value().toString())
                .setStatus(status(transfer))
                .setFailureReason(state.failureReason() == null ? NO_FAILURE : state.failureReason().code())
                .build();
    }

    private static PaymentTransferStatus status(Transfer transfer) {
        return switch (transfer.status()) {
            case CREATED -> PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_CREATED;
            case PENDING_APPROVAL -> PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_PENDING_APPROVAL;
            case APPROVED -> PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_APPROVED;
            case POSTED -> PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_POSTED;
            case FAILED -> PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_FAILED;
            case REVERSED -> PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_REVERSED;
        };
    }

    private static Money money(PaymentAmount amount) {
        if (!AMOUNT_FORMAT.matcher(amount.getAmount()).matches()) {
            throw new InvalidGrpcRequestException("amount must be a decimal string with two fraction digits");
        }
        return Money.of(new BigDecimal(amount.getAmount()), Currencies.fromCode(amount.getCurrency()));
    }

    private static UUID uuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException malformed) {
            throw new InvalidGrpcRequestException(field + " must be a UUID", malformed);
        }
    }
}
