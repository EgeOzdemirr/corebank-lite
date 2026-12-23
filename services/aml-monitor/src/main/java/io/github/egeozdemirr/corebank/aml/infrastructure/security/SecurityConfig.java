package io.github.egeozdemirr.corebank.aml.infrastructure.security;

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
 * Who may call which part of the AML API (ADR-0028): AML analysts and supervisors read a customer's risk score and the
 * sanctions whitelist, analysts propose whitelist entries and supervisors decide on them (ADR-0031, K15); that nobody
 * decides on their own proposal is the domain's rule. Both may open an entry's note, which is recorded.
 * Tokens must name aml-monitor in their audience and a user (libs/security). The roles are checked here: the gateway
 * checks only that a token is valid. Anything not listed is denied. The Kafka consumers and Kafka Streams are no HTTP
 * endpoints and are unaffected.
 */
@Configuration
public class SecurityConfig {

    static final String RISK_SCORE = "/api/v1/aml/customers/*/risk-score";
    static final String WHITELIST = "/api/v1/aml/sanctions-whitelist";
    static final String WHITELIST_ENTRY = WHITELIST + "/*";
    static final String NOTE_REVEALS = WHITELIST_ENTRY + "/note-reveals";

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, ProblemDetailSecurityHandler problemHandler) {
        return http
                // Bearer tokens only: no session and no cookie a browser would send on its own, so no CSRF risk.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, RISK_SCORE, WHITELIST, WHITELIST_ENTRY)
                        .hasAnyAuthority(Roles.AML_ANALYST, Roles.AML_SUPERVISOR)
                        .requestMatchers(HttpMethod.POST, WHITELIST).hasAuthority(Roles.AML_ANALYST)
                        .requestMatchers(HttpMethod.POST, WHITELIST_ENTRY + "/approval",
                                WHITELIST_ENTRY + "/rejection", WHITELIST_ENTRY + "/revocation")
                        .hasAuthority(Roles.AML_SUPERVISOR)
                        .requestMatchers(HttpMethod.POST, NOTE_REVEALS)
                        .hasAnyAuthority(Roles.AML_ANALYST, Roles.AML_SUPERVISOR, Roles.AUDIT_READ)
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
