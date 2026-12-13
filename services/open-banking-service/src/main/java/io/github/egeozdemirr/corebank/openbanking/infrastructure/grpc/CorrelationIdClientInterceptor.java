package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import io.github.egeozdemirr.corebank.openbanking.infrastructure.context.RequestContext;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;

/**
 * Sends the request chain's correlation id as {@code x-correlation-id} (ADR-0019, ADR-0026), which transfer-service
 * puts on the transfer's events: a payment's transfer is audited under the customer's authorisation request. The id
 * is read when the call starts, on the caller's thread, where the logging context holds it.
 */
final class CorrelationIdClientInterceptor implements ClientInterceptor {

    static final Metadata.Key<String> CORRELATION_ID =
            Metadata.Key.of("x-correlation-id", Metadata.ASCII_STRING_MARSHALLER);

    private final RequestContext requestContext;

    CorrelationIdClientInterceptor(RequestContext requestContext) {
        this.requestContext = requestContext;
    }

    @Override
    public <I, O> ClientCall<I, O> interceptCall(MethodDescriptor<I, O> method, CallOptions options, Channel next) {
        String correlationId = requestContext.correlationId();
        return new ForwardingClientCall.SimpleForwardingClientCall<>(next.newCall(method, options)) {
            @Override
            public void start(Listener<O> responseListener, Metadata headers) {
                headers.put(CORRELATION_ID, correlationId);
                super.start(responseListener, headers);
            }
        };
    }
}
