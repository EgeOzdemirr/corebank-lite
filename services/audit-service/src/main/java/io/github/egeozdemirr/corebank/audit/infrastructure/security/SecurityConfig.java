package io.github.egeozdemirr.corebank.audit.infrastructure.security;

import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.UserTokenConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call which HTTP endpoint (ADR-0012). Verifying the audit chain and its index by subject (ADR-0039) and
 * listing its records (ADR-0021) need {@code AUDIT_READ}; itgc-controls' service account may run the two checks too,
 * but reads no record (ADR-0033). Anything not listed is denied. The Kafka consumer is not an HTTP endpoint and is
 * unaffected.
 */
@Configuration
public class SecurityConfig {

    static final String VERIFY = "/audit/verify";
    static final String VERIFY_SUBJECTS = "/audit/subjects/verify";
    static final String RECORDS = "/audit/records";
    private static final String[] API_DOCUMENTATION = {"/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"};

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, ProblemDetailSecurityHandler problemHandler,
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
                    requests.requestMatchers(HttpMethod.GET, VERIFY, VERIFY_SUBJECTS)
                            .hasAnyAuthority(Roles.AUDIT_READ, Roles.ITGC_COLLECTOR)
                            .requestMatchers(HttpMethod.GET, RECORDS).hasAuthority(Roles.AUDIT_READ)
                            .anyRequest().denyAll();
                })
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(new UserTokenConverter()))
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .build();
    }
}
