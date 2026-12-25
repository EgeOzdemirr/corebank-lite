package io.github.egeozdemirr.corebank.aml.infrastructure.security;

import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.StaffTokenConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call which part of the AML API (ADR-0028): AML analysts and supervisors read a customer's risk score, the
 * sanctions whitelist, alerts and cases. Analysts propose whitelist entries (ADR-0031, K15), dismiss alerts and work
 * cases; supervisors decide on whitelist entries and closures and review the sampled dismissals (ADR-0032). That nobody
 * decides on their own work is the domain's rule. Both, and internal auditors, may open notes; AML staff may
 * open a case's parties. Every opening is recorded (ADR-0030), and the case decides which analyst may.
 * Tokens must name aml-monitor in their audience and a user (libs/security), and only a person's token carries roles
 * here, never a service account's ({@link StaffTokenConverter}). The roles are checked here: the gateway
 * checks only that a token is valid. Anything not listed is denied. The Kafka consumers and Kafka Streams are no HTTP
 * endpoints and are unaffected.
 */
@Configuration
public class SecurityConfig {

    static final String RISK_SCORE = "/api/v1/aml/customers/*/risk-score";
    static final String WHITELIST = "/api/v1/aml/sanctions-whitelist";
    static final String WHITELIST_ENTRY = WHITELIST + "/*";
    static final String ALERTS = "/api/v1/aml/alerts";
    static final String ALERT = ALERTS + "/*";
    static final String DISMISSAL_REVIEWS = "/api/v1/aml/dismissal-reviews";
    static final String CASES = "/api/v1/aml/cases";
    static final String CASE = CASES + "/*";
    /** Each key of an evidence pack goes to whoever may open the same data in the case (ADR-0034). */
    static final String[] PARTY_REVEALS = {CASE + "/party-reveals", CASE + "/evidence-parties-key-reveals"};
    static final String[] NOTE_REVEALS = {WHITELIST_ENTRY + "/note-reveals", CASE + "/note-reveals",
        ALERT + "/dismissal-note-reveals", CASE + "/evidence-notes-key-reveals"};

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, ProblemDetailSecurityHandler problemHandler) {
        return http
                // Bearer tokens only: no session and no cookie a browser would send on its own, so no CSRF risk.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, RISK_SCORE, WHITELIST, WHITELIST_ENTRY, ALERTS, ALERT,
                                CASES, CASE, CASE + "/report-draft", CASE + "/undecided-alerts")
                        .hasAnyAuthority(Roles.AML_ANALYST, Roles.AML_SUPERVISOR)
                        .requestMatchers(HttpMethod.GET, CASE + "/evidence-pack")
                        .hasAnyAuthority(Roles.AML_ANALYST, Roles.AML_SUPERVISOR, Roles.AUDIT_READ)
                        .requestMatchers(HttpMethod.GET, DISMISSAL_REVIEWS).hasAuthority(Roles.AML_SUPERVISOR)
                        .requestMatchers(HttpMethod.POST, WHITELIST, ALERT + "/dismissal", CASES, CASE + "/alerts",
                                CASE + "/assignment", CASE + "/notes", CASE + "/closure-proposal")
                        .hasAuthority(Roles.AML_ANALYST)
                        .requestMatchers(HttpMethod.POST, WHITELIST_ENTRY + "/approval",
                                WHITELIST_ENTRY + "/rejection", WHITELIST_ENTRY + "/revocation",
                                ALERT + "/dismissal-review", CASE + "/closure-approval", CASE + "/closure-return")
                        .hasAuthority(Roles.AML_SUPERVISOR)
                        .requestMatchers(HttpMethod.POST, PARTY_REVEALS)
                        .hasAnyAuthority(Roles.AML_ANALYST, Roles.AML_SUPERVISOR)
                        .requestMatchers(HttpMethod.POST, NOTE_REVEALS)
                        .hasAnyAuthority(Roles.AML_ANALYST, Roles.AML_SUPERVISOR, Roles.AUDIT_READ)
                        .anyRequest().denyAll())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(new StaffTokenConverter()))
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .build();
    }
}
