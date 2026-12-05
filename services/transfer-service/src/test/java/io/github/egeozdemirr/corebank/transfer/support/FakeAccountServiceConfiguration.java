package io.github.egeozdemirr.corebank.transfer.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.grpc.server.security.AuthenticationProcessInterceptor;
import org.springframework.grpc.server.security.GrpcSecurity;

/**
 * Serves {@link FakeLedgerService} on the test's in-process gRPC server ({@code @AutoConfigureTestGrpcTransport}).
 * transfer-service validates access tokens, so Spring Boot would also require one on this test server; the real
 * account-service decides that for itself (ADR-0013), so the fake stays open.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FakeAccountServiceConfiguration {

    @Bean
    FakeLedgerService fakeLedgerService() {
        return new FakeLedgerService();
    }

    @Bean
    @GlobalServerInterceptor
    AuthenticationProcessInterceptor openFakeAccountService(GrpcSecurity grpcSecurity) throws Exception {
        return grpcSecurity.authorizeRequests(requests -> requests.allRequests().permitAll()).build();
    }
}
