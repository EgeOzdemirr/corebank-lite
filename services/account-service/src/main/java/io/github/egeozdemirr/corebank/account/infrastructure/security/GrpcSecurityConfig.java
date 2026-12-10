package io.github.egeozdemirr.corebank.account.infrastructure.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.grpc.server.security.AuthenticationProcessInterceptor;
import org.springframework.grpc.server.security.GrpcSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Access rules of the internal gRPC API (ADR-0013), per method. Every call, including reflection and health, needs an
 * access token that the HTTP API would accept too (same signature, issuer and {@code aud=account-service} checks).
 * The two lookups of a customer account accept {@code LEDGER_POSTING} (transfer-service) or {@code ACCOUNT_LOOKUP}
 * (open-banking-service); the balances and entries of {@code AccountInformationService} accept only
 * {@code ACCOUNT_LOOKUP}; every other method, postings and reversals included, and any method added later, needs
 * {@code LEDGER_POSTING}. A missing or invalid token is UNAUTHENTICATED, a token without the method's role
 * PERMISSION_DENIED. Transport encryption is the server's TLS ({@code spring.grpc.server.ssl}).
 */
@Configuration
class GrpcSecurityConfig {

    /** The service's full gRPC name; the security layer matches calls by their full method name. */
    static final String LEDGER_SERVICE = "corebank.ledger.v1.LedgerService/";
    /** Reads only: they return an account's id, IBAN, currency, status and owner, and change nothing. */
    static final String[] LOOKUP_METHODS = {LEDGER_SERVICE + "GetCustomerAccount",
        LEDGER_SERVICE + "FindCustomerAccountByIban"};
    /**
     * Balances and ledger entries of customer accounts, for open-banking-service's account information (ADR-0026). Only
     * ACCOUNT_LOOKUP: transfer-service posts and has no reason to read them.
     */
    static final String ACCOUNT_INFORMATION_SERVICE = "corebank.ledger.v1.AccountInformationService/";
    static final String[] ACCOUNT_INFORMATION_METHODS = {ACCOUNT_INFORMATION_SERVICE + "GetAccountBalance",
        ACCOUNT_INFORMATION_SERVICE + "ListAccountEntries"};

    // GrpcSecurity's builder API declares a plain Exception; there is nothing to recover from at startup.
    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @Bean
    @GlobalServerInterceptor
    AuthenticationProcessInterceptor grpcSecurityInterceptor(GrpcSecurity grpcSecurity, JwtDecoder jwtDecoder,
                                                             RequesterTokenConverter tokenConverter) throws Exception {
        return grpcSecurity
                .authorizeRequests(requests -> requests
                        .methods(LOOKUP_METHODS).hasAnyAuthority(Roles.LEDGER_POSTING, Roles.ACCOUNT_LOOKUP)
                        .methods(ACCOUNT_INFORMATION_METHODS).hasAuthority(Roles.ACCOUNT_LOOKUP)
                        .allRequests().hasAuthority(Roles.LEDGER_POSTING))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(tokenConverter)))
                .build();
    }
}
