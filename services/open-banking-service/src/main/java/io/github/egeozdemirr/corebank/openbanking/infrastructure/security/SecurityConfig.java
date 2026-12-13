package io.github.egeozdemirr.corebank.openbanking.infrastructure.security;

import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call which part of the open banking API (ADR-0026): a third party ({@code OB_TPP}) asks for consents, reads
 * the ones it asked for and accounts under them, and initiates and follows payments; a customer lists and answers the
 * consents and payments asked of them. Which consent or payment a caller may see the use cases decide, answering 404
 * for anyone else's. Anything not listed is denied.
 */
@Configuration
public class SecurityConfig {

    static final String TPP_CONSENTS = "/api/v1/open-banking/consents";
    static final String CUSTOMER_CONSENTS = "/api/v1/open-banking/customer/consents";
    /** Account information under a consent (ADR-0026). */
    static final String TPP_ACCOUNTS = TPP_CONSENTS + "/*/accounts";
    /** Payment initiation (ADR-0026). */
    static final String TPP_PAYMENTS = "/api/v1/open-banking/payments";
    static final String CUSTOMER_PAYMENTS = "/api/v1/open-banking/customer/payments";

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, CallerTokenConverter tokenConverter,
                                    ProblemDetailSecurityHandler problemHandler) {
        return http
                // Bearer tokens only: no session and no cookie a browser would send on its own, so no CSRF risk.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(TPP_CONSENTS, TPP_CONSENTS + "/*", TPP_ACCOUNTS,
                                TPP_ACCOUNTS + "/*/balance", TPP_ACCOUNTS + "/*/transactions", TPP_PAYMENTS,
                                TPP_PAYMENTS + "/*")
                        .hasAuthority(Authorities.OB_TPP)
                        .requestMatchers(CUSTOMER_CONSENTS, CUSTOMER_CONSENTS + "/**", CUSTOMER_PAYMENTS,
                                CUSTOMER_PAYMENTS + "/**")
                        .hasAuthority(Authorities.CUSTOMER)
                        .anyRequest().denyAll())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(tokenConverter))
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .build();
    }
}
