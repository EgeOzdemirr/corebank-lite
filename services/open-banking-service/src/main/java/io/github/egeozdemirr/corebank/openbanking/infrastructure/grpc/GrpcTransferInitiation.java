package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.GetPaymentTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.InitiatePaymentRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentAmount;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentInitiationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransfer;
import io.github.egeozdemirr.corebank.openbanking.application.TransferOutcome;
import io.github.egeozdemirr.corebank.openbanking.application.TransferServiceUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.TransferState;
import io.github.egeozdemirr.corebank.openbanking.application.TransferStatus;
import io.github.egeozdemirr.corebank.openbanking.application.port.TransferInitiation;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Creditor;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Calls transfer-service's {@code PaymentInitiationService} (ADR-0026) with this service's own token. The request
 * names the customer's login, which becomes the transfer's maker, and the payee, which goes to transfer-service only:
 * no log line, metric or trace attribute here holds it. A failure is logged with its status and code only.
 */
@Component
class GrpcTransferInitiation implements TransferInitiation {

    private static final Logger LOG = LoggerFactory.getLogger(GrpcTransferInitiation.class);
    private static final String STATUS_PREFIX = "PAYMENT_TRANSFER_STATUS_";

    private final PaymentInitiationServiceGrpc.PaymentInitiationServiceBlockingStub transferService;
    private final TransferServiceProperties properties;

    GrpcTransferInitiation(PaymentInitiationServiceGrpc.PaymentInitiationServiceBlockingStub transferService,
                           TransferServiceProperties properties) {
        this.transferService = transferService;
        this.properties = properties;
    }

    @Override
    public TransferOutcome initiate(Payment payment) {
        try {
            PaymentTransfer transfer = withDeadline().initiatePayment(requestOf(payment));
            return new TransferOutcome.Created(new TransferId(UUID.fromString(transfer.getTransferId())));
        } catch (StatusRuntimeException failure) {
            Optional<String> refusal = TransferServiceAnswers.refusalCode(failure);
            if (refusal.isPresent()) {
                LOG.info("transfer-service refused a payment: status={}, errorCode={}", failure.getStatus().getCode(),
                        refusal.get());
                return new TransferOutcome.Refused(new FailureReason(refusal.get()));
            }
            LOG.error("Payment initiation outcome unknown: status={}", failure.getStatus().getCode());
            throw new TransferServiceUnavailableException(failure);
        }
    }

    @Override
    public Optional<TransferState> stateOf(TransferId transfer) {
        try {
            PaymentTransfer found = withDeadline().getPaymentTransfer(GetPaymentTransferRequest.newBuilder()
                    .setTransferId(transfer.value().toString()).build());
            return Optional.of(stateOf(found));
        } catch (StatusRuntimeException failure) {
            if (failure.getStatus().getCode() == Status.Code.NOT_FOUND) {
                return Optional.empty();
            }
            LOG.error("Transfer status read failed: status={}", failure.getStatus().getCode());
            throw new TransferServiceUnavailableException(failure);
        }
    }

    private PaymentInitiationServiceGrpc.PaymentInitiationServiceBlockingStub withDeadline() {
        return transferService.withDeadlineAfter(properties.callDeadline().toMillis(), TimeUnit.MILLISECONDS);
    }

    private static InitiatePaymentRequest requestOf(Payment payment) {
        PaymentRequest request = payment.request();
        Creditor creditor = payment.progress().creditor()
                .orElseThrow(() -> new IllegalStateException("A final payment is never sent to transfer-service"));
        String maker = payment.progress().authorisedBy()
                .orElseThrow(() -> new IllegalStateException("Only an authorised payment is sent to transfer-service"))
                .value();
        return InitiatePaymentRequest.newBuilder()
                .setPaymentId(payment.id().value().toString())
                .setCustomerUserId(maker)
                .setCustomerId(request.customerId().value().toString())
                .setDebtorAccountId(request.debtorAccountId().value().toString())
                .setCreditorIban(creditor.iban().value())
                .setCreditorName(creditor.name().value())
                .setAmount(PaymentAmount.newBuilder()
                        .setAmount(request.amount().value().toPlainString())
                        .setCurrency(request.amount().currency().getCurrencyCode()))
                .build();
    }

    private static TransferState stateOf(PaymentTransfer transfer) {
        TransferStatus status = TransferStatus.valueOf(transfer.getStatus().name().substring(STATUS_PREFIX.length()));
        FailureReason failure = transfer.getFailureReason().isEmpty() ? null
                : new FailureReason(transfer.getFailureReason());
        return new TransferState(status, failure);
    }
}
