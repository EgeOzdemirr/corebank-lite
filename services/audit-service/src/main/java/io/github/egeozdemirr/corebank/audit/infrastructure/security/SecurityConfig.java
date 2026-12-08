package io.github.egeozdemirr.corebank.audit.infrastructure.security;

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
 * Who may call which HTTP endpoint (ADR-0012). Verifying the audit chain and listing its records (ADR-0021) need
 * {@code AUDIT_READ}; anything not listed is denied. The Kafka consumer is not an HTTP endpoint and is unaffected.
 */
@Configuration
@EnableConfigurationProperties(TokenProperties.class)
public class SecurityConfig {

    static final String VERIFY = "/audit/verify";
    static final String RECORDS = "/audit/records";
    private static final String[] API_DOCUMENTATION = {"/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"};

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, AccessTokenConverter tokenConverter,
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
                    requests.requestMatchers(HttpMethod.GET, VERIFY, RECORDS).hasAuthority(Roles.AUDIT_READ)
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
