package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.grpc.server.security.AuthenticationProcessInterceptor;
import org.springframework.grpc.server.security.GrpcSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Access rules of the internal gRPC API (ADR-0013, ADR-0026). The two methods of the payment initiation API need an
 * access token that the HTTP API would accept too (same signature, issuer and {@code aud=transfer-service} checks)
 * with the realm role {@code PAYMENT_INITIATION}; every other call, health, reflection and any method added later
 * included, is refused until a rule names it. A missing or invalid token is UNAUTHENTICATED, a token without the
 * role PERMISSION_DENIED. Transport encryption is the server's TLS ({@code spring.grpc.server.ssl}).
 */
@Configuration
class GrpcSecurityConfig {

    /** The service's full gRPC name; the security layer matches calls by their full method name. */
    static final String PAYMENT_INITIATION_SERVICE = "corebank.transfers.v1.PaymentInitiationService/";
    static final String[] PAYMENT_INITIATION_METHODS = {PAYMENT_INITIATION_SERVICE + "InitiatePayment",
        PAYMENT_INITIATION_SERVICE + "GetPaymentTransfer"};

    // GrpcSecurity's builder API declares a plain Exception; there is nothing to recover from at startup.
    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @Bean
    @GlobalServerInterceptor
    AuthenticationProcessInterceptor grpcSecurityInterceptor(GrpcSecurity grpcSecurity, JwtDecoder jwtDecoder,
                                                             RelayTokenConverter tokenConverter) throws Exception {
        return grpcSecurity
                .authorizeRequests(requests -> requests
                        .methods(PAYMENT_INITIATION_METHODS).hasAuthority(Roles.PAYMENT_INITIATION)
                        .allRequests().denyAll())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(tokenConverter)))
                .build();
    }
}
