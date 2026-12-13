package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.GetPaymentTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentInitiationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransfer;
import io.grpc.ClientInterceptors;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** The transfer-service channel names the request chain, so a payment's transfer is audited under it (ADR-0019). */
class CorrelationIdClientInterceptorTest {

    @Test
    void call_carriesTheCorrelationIdOfTheCallersRequest() throws IOException {
        AtomicReference<String> received = new AtomicReference<>();
        ServerInterceptor capture = new ServerInterceptor() {
            @Override
            public <I, O> ServerCall.Listener<I> interceptCall(ServerCall<I, O> call, Metadata headers,
                                                               ServerCallHandler<I, O> next) {
                received.set(headers.get(CorrelationIdClientInterceptor.CORRELATION_ID));
                return next.startCall(call, headers);
            }
        };
        String name = InProcessServerBuilder.generateName();
        Server server = InProcessServerBuilder.forName(name).directExecutor()
                .addService(ServerInterceptors.intercept(new AnsweringTransferService(), capture)).build().start();
        ManagedChannel channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        try {
            PaymentInitiationServiceGrpc.newBlockingStub(ClientInterceptors.intercept(channel,
                    new CorrelationIdClientInterceptor(() -> "correlation-payment-1")))
                    .getPaymentTransfer(GetPaymentTransferRequest.newBuilder()
                            .setTransferId(UUID.randomUUID().toString()).build());
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }

        assertThat(received.get()).isEqualTo("correlation-payment-1");
    }

    private static final class AnsweringTransferService
            extends PaymentInitiationServiceGrpc.PaymentInitiationServiceImplBase {

        @Override
        public void getPaymentTransfer(GetPaymentTransferRequest request, StreamObserver<PaymentTransfer> responses) {
            responses.onNext(PaymentTransfer.newBuilder().setTransferId(request.getTransferId()).build());
            responses.onCompleted();
        }
    }
}
