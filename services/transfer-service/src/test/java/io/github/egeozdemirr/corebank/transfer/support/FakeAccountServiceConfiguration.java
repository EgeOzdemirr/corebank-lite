package io.github.egeozdemirr.corebank.transfer.support;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerMethodDefinition;
import io.grpc.ServerServiceDefinition;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * Serves {@link FakeLedgerService} on the test's gRPC server, and stands in for Keycloak's token endpoint with
 * {@link FakeTokenEndpoint}, so the client sends its service account token as in production (ADR-0013). The fake
 * records each call's {@code authorization} header instead of validating it; validating the token is the real
 * account-service's job, tested there.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FakeAccountServiceConfiguration {

    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    @Bean
    FakeLedgerService fakeLedgerService() {
        return new FakeLedgerService();
    }

    @Bean(destroyMethod = "close")
    FakeTokenEndpoint fakeTokenEndpoint() {
        return FakeTokenEndpoint.start();
    }

    @Bean
    DynamicPropertyRegistrar fakeTokenEndpointUri(FakeTokenEndpoint fakeTokenEndpoint) {
        return registry -> registry.add("spring.security.oauth2.client.provider.corebank.token-uri",
                fakeTokenEndpoint::tokenUri);
    }

    /**
     * The fake shares the test's gRPC server with transfer-service's own payment initiation API, whose security rules
     * refuse every other service. The fake stands in for another service, so its calls must not pass through them:
     * this interceptor runs first and hands the fake's calls straight to the fake, recording their authorization
     * header; every other call continues through transfer-service's interceptors.
     */
    @Bean
    @GlobalServerInterceptor
    ServerInterceptor fakeAccountServiceCalls(FakeLedgerService fakeLedgerService) {
        return new FakeAccountServiceCalls(fakeLedgerService);
    }

    private static final class FakeAccountServiceCalls implements ServerInterceptor, Ordered {

        private final FakeLedgerService fakeLedgerService;
        private final ServerServiceDefinition unintercepted;

        private FakeAccountServiceCalls(FakeLedgerService fakeLedgerService) {
            this.fakeLedgerService = fakeLedgerService;
            this.unintercepted = fakeLedgerService.bindService();
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }

        @Override
        public <RequestT, ResponseT> ServerCall.Listener<RequestT> interceptCall(
                ServerCall<RequestT, ResponseT> call, Metadata headers, ServerCallHandler<RequestT, ResponseT> next) {
            ServerMethodDefinition<?, ?> fakeMethod =
                    unintercepted.getMethod(call.getMethodDescriptor().getFullMethodName());
            if (fakeMethod == null) {
                return next.startCall(call, headers);
            }
            fakeLedgerService.recordAuthorization(headers.get(AUTHORIZATION));
            @SuppressWarnings("unchecked")
            ServerCallHandler<RequestT, ResponseT> fakeHandler =
                    (ServerCallHandler<RequestT, ResponseT>) fakeMethod.getServerCallHandler();
            return fakeHandler.startCall(call, headers);
        }
    }
}
