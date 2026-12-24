package io.github.egeozdemirr.corebank.itgc.infrastructure.security;

import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.UserTokenConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call which part of the ITGC API (ADR-0033): the control reviewer and auditors read the segregation of duties
 * matrix, the controls' runs and their findings. The staff the controls look at read nothing here. Tokens must name
 * itgc-controls in their audience and a user (libs/security); the gateway checks only that a token is valid. Anything
 * not listed is denied.
 */
@Configuration
public class SecurityConfig {

    static final String SOD_MATRIX = "/api/v1/itgc/sod-matrix";
    static final String CONTROL_RUNS = "/api/v1/itgc/control-runs";
    static final String CONTROL_RUN = "/api/v1/itgc/control-runs/{id}";
    static final String FINDINGS = "/api/v1/itgc/findings";

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, ProblemDetailSecurityHandler problemHandler) {
        return http
                // Bearer tokens only: no session and no cookie a browser would send on its own, so no CSRF risk.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, SOD_MATRIX, CONTROL_RUNS, CONTROL_RUN, FINDINGS)
                        .hasAnyAuthority(Roles.ITGC_REVIEWER, Roles.AUDIT_READ)
                        .anyRequest().denyAll())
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
