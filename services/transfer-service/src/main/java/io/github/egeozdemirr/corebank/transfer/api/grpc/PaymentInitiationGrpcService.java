package io.github.egeozdemirr.corebank.transfer.api.grpc;

import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.GetPaymentTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.InitiatePaymentRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentInitiationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransfer;
import io.github.egeozdemirr.corebank.transfer.application.InitiatePaymentService;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.InitiatingClient;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * gRPC translation only, like a controller: request to command, transfer to message (ADR-0026). The relaying service
 * is the authenticated caller, named by its client id; the security rules let only {@code PAYMENT_INITIATION} in.
 * Exceptions are not caught here; {@link GrpcExceptionTranslator} turns them into statuses.
 */
@GrpcService
public class PaymentInitiationGrpcService extends PaymentInitiationServiceGrpc.PaymentInitiationServiceImplBase {

    private final InitiatePaymentService initiatePaymentService;

    public PaymentInitiationGrpcService(InitiatePaymentService initiatePaymentService) {
        this.initiatePaymentService = initiatePaymentService;
    }

    @Override
    public void initiatePayment(InitiatePaymentRequest request, StreamObserver<PaymentTransfer> response) {
        complete(response, PaymentInitiationGrpcMapper.toMessage(initiatePaymentService.initiate(
                PaymentInitiationGrpcMapper.toCommand(request, caller()))));
    }

    @Override
    public void getPaymentTransfer(GetPaymentTransferRequest request, StreamObserver<PaymentTransfer> response) {
        complete(response, PaymentInitiationGrpcMapper.toMessage(initiatePaymentService.getPaymentTransfer(
                PaymentInitiationGrpcMapper.transferId(request.getTransferId()), caller())));
    }

    /** The security rules ran before this method; a call without an authenticated client never gets this far. */
    private static InitiatingClient caller() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            throw new AuthenticationCredentialsNotFoundException("The call has no authenticated client");
        }
        return new InitiatingClient(authentication.getName());
    }

    private static <T> void complete(StreamObserver<T> response, T message) {
        response.onNext(message);
        response.onCompleted();
    }
}
