package io.github.egeozdemirr.corebank.account.infrastructure.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.grpc.server.security.AuthenticationProcessInterceptor;
import org.springframework.grpc.server.security.GrpcSecurity;

/**
 * Access rules of the internal gRPC ledger API. With Spring Security on the classpath, Spring Boot would otherwise
 * require an access token on every call, which transfer-service does not send yet: it gets its service account token
 * and TLS together in the next step of week 4 (ADR-0013). Until then the API stays as ADR-0004 left it, reachable only
 * inside the service network.
 */
@Configuration
class GrpcSecurityConfig {

    // GrpcSecurity's builder API declares a plain Exception; there is nothing to recover from at startup.
    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @Bean
    @GlobalServerInterceptor
    AuthenticationProcessInterceptor grpcSecurityInterceptor(GrpcSecurity grpcSecurity) throws Exception {
        return grpcSecurity
                .authorizeRequests(requests -> requests.allRequests().permitAll())
                .build();
    }
}
