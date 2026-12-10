package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import java.util.function.Supplier;
import org.slf4j.MDC;

/**
 * The gRPC counterpart of {@link LoggingContextFilter} (ADR-0019, ADR-0026): the caller's {@code x-correlation-id},
 * checked by {@link CorrelationIds}, is in the logging context whenever the call's code runs, so its log lines and the
 * events it publishes carry it. gRPC may run each step of a call on another thread, so every step sets it and removes
 * it afterwards. The actor is not taken from the token: the caller is a service relaying a customer's payment, and the
 * use case names the customer ({@code ActorContext#runFor}). {@code I} and {@code O} are the call's request and
 * response messages.
 */
final class GrpcRequestContextInterceptor implements ServerInterceptor {

    static final Metadata.Key<String> CORRELATION_ID =
            Metadata.Key.of("x-correlation-id", Metadata.ASCII_STRING_MARSHALLER);

    @Override
    public <I, O> ServerCall.Listener<I> interceptCall(
            ServerCall<I, O> call, Metadata headers, ServerCallHandler<I, O> next) {
        String correlationId = CorrelationIds.fromCaller(headers.get(CORRELATION_ID));
        ServerCall.Listener<I> listener = withCorrelationId(correlationId, () -> next.startCall(call, headers));
        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<>(listener) {

            @Override
            public void onMessage(I message) {
                run(correlationId, () -> super.onMessage(message));
            }

            @Override
            public void onHalfClose() {
                run(correlationId, super::onHalfClose);
            }

            @Override
            public void onCancel() {
                run(correlationId, super::onCancel);
            }

            @Override
            public void onComplete() {
                run(correlationId, super::onComplete);
            }

            @Override
            public void onReady() {
                run(correlationId, super::onReady);
            }
        };
    }

    private static void run(String correlationId, Runnable step) {
        withCorrelationId(correlationId, () -> {
            step.run();
            return null;
        });
    }

    private static <T> T withCorrelationId(String correlationId, Supplier<T> step) {
        MDC.put(MdcRequestContext.CORRELATION_ID_KEY, correlationId);
        try {
            return step.get();
        } finally {
            MDC.remove(MdcRequestContext.CORRELATION_ID_KEY);
        }
    }
}
