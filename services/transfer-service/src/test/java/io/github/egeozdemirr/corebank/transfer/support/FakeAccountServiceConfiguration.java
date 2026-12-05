package io.github.egeozdemirr.corebank.transfer.support;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.grpc.server.security.AuthenticationProcessInterceptor;
import org.springframework.grpc.server.security.GrpcSecurity;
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

    // GrpcSecurity's builder API declares a plain Exception.
    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @Bean
    @GlobalServerInterceptor
    AuthenticationProcessInterceptor openFakeAccountService(GrpcSecurity grpcSecurity) throws Exception {
        return grpcSecurity.authorizeRequests(requests -> requests.allRequests().permitAll()).build();
    }

    @Bean
    @GlobalServerInterceptor
    ServerInterceptor recordAuthorization(FakeLedgerService fakeLedgerService) {
        return new ServerInterceptor() {
            @Override
            public <RequestT, ResponseT> ServerCall.Listener<RequestT> interceptCall(
                    ServerCall<RequestT, ResponseT> call, Metadata headers,
                    ServerCallHandler<RequestT, ResponseT> next) {
                fakeLedgerService.recordAuthorization(headers.get(AUTHORIZATION));
                return next.startCall(call, headers);
            }
        };
    }
}
