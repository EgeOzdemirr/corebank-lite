package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.protobuf.Any;
import com.google.protobuf.ByteString;
import com.google.rpc.ErrorInfo;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.GetPaymentTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.InitiatePaymentRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentInitiationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransfer;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransferStatus;
import io.github.egeozdemirr.corebank.openbanking.application.TransferOutcome;
import io.github.egeozdemirr.corebank.openbanking.application.TransferServiceUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.TransferState;
import io.github.egeozdemirr.corebank.openbanking.application.TransferStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CustomerUserId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import io.github.egeozdemirr.corebank.openbanking.support.TestPayments;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.protobuf.StatusProto;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The request sent to transfer-service and the translation of its answers (ADR-0026), over an in-process gRPC server
 * (TLS and tokens: e2e). Only a refusal transfer-service itself explains fails a payment; anything else leaves the
 * outcome unknown.
 */
class GrpcTransferInitiationTest {

    private static final String TRANSFER_ID = UUID.randomUUID().toString();
    private static final CustomerUserId LOGIN = new CustomerUserId("customer-login");

    private final AtomicReference<StatusRuntimeException> failure = new AtomicReference<>();
    private final AtomicReference<InitiatePaymentRequest> received = new AtomicReference<>();
    private final AtomicReference<PaymentTransfer> transfer = new AtomicReference<>(PaymentTransfer.newBuilder()
            .setTransferId(TRANSFER_ID).setStatus(PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_POSTED).build());
    private Server server;
    private ManagedChannel channel;
    private GrpcTransferInitiation initiation;

    @BeforeEach
    void startTransferService() throws IOException {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor().addService(new ScriptedTransferService())
                .build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        initiation = new GrpcTransferInitiation(PaymentInitiationServiceGrpc.newBlockingStub(channel),
                new TransferServiceProperties(Duration.ofSeconds(2)));
    }

    /** Answers with {@link #transfer}, or fails with {@link #failure} if one is set. */
    private final class ScriptedTransferService extends PaymentInitiationServiceGrpc.PaymentInitiationServiceImplBase {

        @Override
        public void initiatePayment(InitiatePaymentRequest request, StreamObserver<PaymentTransfer> responses) {
            received.set(request);
            answer(responses);
        }

        @Override
        public void getPaymentTransfer(GetPaymentTransferRequest request, StreamObserver<PaymentTransfer> responses) {
            answer(responses);
        }

        private void answer(StreamObserver<PaymentTransfer> responses) {
            if (failure.get() != null) {
                responses.onError(failure.get());
                return;
            }
            responses.onNext(transfer.get());
            responses.onCompleted();
        }
    }

    @AfterEach
    void stopTransferService() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void initiation_sendsThePaymentAsTheLogin_andReturnsTheTransfer() {
        Payment payment = authorisedPayment();

        TransferOutcome outcome = initiation.initiate(payment);

        assertThat(outcome).isEqualTo(new TransferOutcome.Created(new TransferId(UUID.fromString(TRANSFER_ID))));
        InitiatePaymentRequest request = received.get();
        assertThat(request.getPaymentId()).isEqualTo(payment.id().value().toString());
        assertThat(request.getCustomerUserId()).isEqualTo(LOGIN.value());
        assertThat(request.getCustomerId()).isEqualTo(payment.request().customerId().value().toString());
        assertThat(request.getDebtorAccountId()).isEqualTo(payment.request().debtorAccountId().value().toString());
        assertThat(request.getCreditorIban()).isEqualTo(payment.progress().creditor().orElseThrow().iban().value());
        assertThat(request.getCreditorName()).isEqualTo(TestPayments.CREDITOR_NAME.value());
        assertThat(request.getAmount().getAmount()).isEqualTo("125.50");
        assertThat(request.getAmount().getCurrency()).isEqualTo("TRY");
    }

    @Test
    void refusalExplainedByTransferService_failsThePaymentWithItsCode() {
        for (Status.Code code : new Status.Code[] {Status.Code.FAILED_PRECONDITION, Status.Code.INVALID_ARGUMENT,
            Status.Code.NOT_FOUND, Status.Code.PERMISSION_DENIED, Status.Code.ALREADY_EXISTS}) {
            failure.set(explained(code, TransferServiceAnswers.ERROR_DOMAIN, "DAILY_LIMIT_EXCEEDED"));

            assertThat(initiation.initiate(authorisedPayment()))
                    .isEqualTo(new TransferOutcome.Refused(new FailureReason("DAILY_LIMIT_EXCEEDED")));
        }
    }

    @Test
    void anythingElse_leavesTheOutcomeUnknown() {
        StatusRuntimeException[] unknown = {
            Status.UNAVAILABLE.asRuntimeException(),
            Status.FAILED_PRECONDITION.withDescription("no details").asRuntimeException(),
            explained(Status.Code.UNAVAILABLE, TransferServiceAnswers.ERROR_DOMAIN, "TRANSFER_SERVICE_BUSY"),
            explained(Status.Code.INTERNAL, TransferServiceAnswers.ERROR_DOMAIN, "INTERNAL_ERROR"),
            explained(Status.Code.FAILED_PRECONDITION, "a-proxy", "DAILY_LIMIT_EXCEEDED"),
            explained(Status.Code.PERMISSION_DENIED, TransferServiceAnswers.ERROR_DOMAIN, "FORBIDDEN"),
            explained(Status.Code.UNAUTHENTICATED, TransferServiceAnswers.ERROR_DOMAIN, "UNAUTHENTICATED"),
            withUnreadableDetail(),
        };
        for (StatusRuntimeException answer : unknown) {
            failure.set(answer);

            assertThatThrownBy(() -> initiation.initiate(authorisedPayment()))
                    .as(answer.getStatus().toString()).isInstanceOf(TransferServiceUnavailableException.class);
        }
    }

    @Test
    void transferState_isReadLive_andAnUnknownTransferIsNone() {
        transfer.set(PaymentTransfer.newBuilder().setTransferId(TRANSFER_ID)
                .setStatus(PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_FAILED).setFailureReason("POSTING_FAILED")
                .build());
        TransferId id = new TransferId(UUID.fromString(TRANSFER_ID));

        assertThat(initiation.stateOf(id))
                .contains(new TransferState(TransferStatus.FAILED, new FailureReason("POSTING_FAILED")));
        transfer.set(transfer.get().toBuilder()
                .setStatus(PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_PENDING_APPROVAL).setFailureReason("")
                .build());
        assertThat(initiation.stateOf(id)).contains(new TransferState(TransferStatus.PENDING_APPROVAL, null));
        failure.set(Status.NOT_FOUND.asRuntimeException());
        assertThat(initiation.stateOf(id)).isEmpty();
        failure.set(Status.UNAVAILABLE.asRuntimeException());
        assertThatThrownBy(() -> initiation.stateOf(id)).isInstanceOf(TransferServiceUnavailableException.class);
    }

    private static Payment authorisedPayment() {
        Payment payment = TestPayments.received(TestPayments.request(new TppClientId("synthetic-tpp"),
                new ConsentId(UUID.randomUUID()), new CustomerId(UUID.randomUUID()), new AccountId(UUID.randomUUID())),
                Instant.parse("2026-12-10T09:00:00Z"));
        payment.startAuthorisation(LOGIN, Instant.parse("2026-12-10T09:01:00Z"));
        return payment;
    }

    private static StatusRuntimeException explained(Status.Code code, String domain, String reason) {
        return StatusProto.toStatusRuntimeException(com.google.rpc.Status.newBuilder().setCode(code.value())
                .setMessage("refused").addDetails(Any.pack(ErrorInfo.newBuilder().setDomain(domain).setReason(reason)
                        .build())).build());
    }

    /** A detail that claims to be an ErrorInfo but is something else. */
    private static StatusRuntimeException withUnreadableDetail() {
        Any notAnErrorInfo = Any.newBuilder().setTypeUrl("type.googleapis.com/google.rpc.ErrorInfo")
                .setValue(ByteString.copyFrom(new byte[] {(byte) 0xFF})).build();
        return StatusProto.toStatusRuntimeException(com.google.rpc.Status.newBuilder()
                .setCode(Status.Code.FAILED_PRECONDITION.value()).setMessage("refused").addDetails(notAnErrorInfo)
                .build());
    }
}
