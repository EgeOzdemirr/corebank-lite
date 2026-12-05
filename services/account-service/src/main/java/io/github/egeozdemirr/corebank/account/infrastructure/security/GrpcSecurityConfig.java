package io.github.egeozdemirr.corebank.account.infrastructure.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.grpc.server.security.AuthenticationProcessInterceptor;
import org.springframework.grpc.server.security.GrpcSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Access rule of the internal gRPC API (ADR-0013): every call, including reflection and health, needs an access token
 * that the HTTP API would accept too (same signature, issuer and {@code aud=account-service} checks) and that carries
 * {@code LEDGER_POSTING}, which only transfer-service's service account holds. A missing or invalid token is
 * UNAUTHENTICATED, a token without the role PERMISSION_DENIED. Transport encryption is the server's TLS
 * ({@code spring.grpc.server.ssl}).
 */
@Configuration
class GrpcSecurityConfig {

    // GrpcSecurity's builder API declares a plain Exception; there is nothing to recover from at startup.
    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @Bean
    @GlobalServerInterceptor
    AuthenticationProcessInterceptor grpcSecurityInterceptor(GrpcSecurity grpcSecurity, JwtDecoder jwtDecoder,
                                                             RequesterTokenConverter tokenConverter) throws Exception {
        return grpcSecurity
                .authorizeRequests(requests -> requests.allRequests().hasAuthority(Roles.LEDGER_POSTING))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(tokenConverter)))
                .build();
    }
}
