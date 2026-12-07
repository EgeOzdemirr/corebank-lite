package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call which HTTP endpoint (ADR-0012). Creating a transfer needs {@code TRANSFER_CREATE}, requesting its
 * reversal {@code TRANSFER_REVERSE}, deciding either {@code TRANSFER_APPROVE}; reading one needs any valid token, and
 * the use case then hides transfers and reversals the caller may not see. Which source account a customer may debit,
 * and that a checker is not the maker, the use cases decide. Anything not listed is denied. The rules run before the
 * idempotency check, so a refused request claims no key.
 */
@Configuration
@EnableConfigurationProperties(TokenProperties.class)
public class SecurityConfig {

    static final String TRANSFERS = "/api/v1/transfers";
    private static final String REVERSALS = TRANSFERS + "/*/reversals";
    /** Reversals of all transfers: the reviewers' queue. */
    private static final String REVERSAL_QUEUE = "/api/v1/reversals";
    private static final String[] DECISIONS = {TRANSFERS + "/*/approval", TRANSFERS + "/*/rejection",
        REVERSALS + "/*/approval", REVERSALS + "/*/rejection"};
    private static final String[] API_DOCUMENTATION = {"/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"};

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, RequesterTokenConverter tokenConverter,
                                    ProblemDetailSecurityHandler problemHandler,
                                    @Value("${corebank.security.public-api-documentation:false}")
                                    boolean publicApiDocumentation) {
        return http
                // Bearer tokens only: no session and no cookie a browser would send on its own, so no CSRF risk.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> {
                    if (publicApiDocumentation) {
                        requests.requestMatchers(API_DOCUMENTATION).permitAll();
                    }
                    requests.requestMatchers(HttpMethod.POST, TRANSFERS).hasAuthority(Roles.TRANSFER_CREATE)
                            .requestMatchers(HttpMethod.POST, REVERSALS).hasAuthority(Roles.TRANSFER_REVERSE)
                            .requestMatchers(HttpMethod.POST, DECISIONS).hasAuthority(Roles.TRANSFER_APPROVE)
                            .requestMatchers(HttpMethod.GET, REVERSAL_QUEUE)
                            .hasAnyAuthority(Roles.TRANSFER_APPROVE, Roles.TRANSFER_REVERSE)
                            // The use cases limit a list or a read to what the requester may see: a single
                            // reversal only to reviewers, answering anyone else with 404.
                            .requestMatchers(HttpMethod.GET, TRANSFERS, TRANSFERS + "/*", REVERSALS + "/*")
                            .authenticated()
                            .anyRequest().denyAll();
                })
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(tokenConverter))
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .build();
    }

    /** Keys are fetched from the realm on first use and cached, so the service starts while Keycloak is down. */
    @Bean
    JwtDecoder jwtDecoder(TokenProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri().toString()).build();
        decoder.setJwtValidator(TokenRules.validator(properties));
        return decoder;
    }
}
