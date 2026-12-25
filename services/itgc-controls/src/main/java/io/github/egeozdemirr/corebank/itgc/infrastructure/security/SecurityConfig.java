package io.github.egeozdemirr.corebank.itgc.infrastructure.security;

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
 * Who may call which part of the ITGC API (ADR-0033): the control reviewer and auditors read the segregation of
 * duties matrix, the controls' runs, their findings and the access reviews; only the reviewer opens a review. The
 * reviewer decides in it, and information security on the reviewers' own access; which account is whose to decide on is
 * the domain's rule. Reviewers and auditors have evidence packs made and read them, but only auditors are given the key
 * of the file that names people (ADR-0034). The staff the controls look at read nothing here, and only a person has a
 * role here ({@link StaffTokenConverter}). Tokens must name itgc-controls in their audience and a user (libs/security);
 * the gateway checks only that a token is valid. Anything not listed is denied.
 */
@Configuration
public class SecurityConfig {

    static final String SOD_MATRIX = "/api/v1/itgc/sod-matrix";
    static final String CONTROLS = "/api/v1/itgc/controls";
    static final String CONTROL_RUNS = "/api/v1/itgc/control-runs";
    static final String CONTROL_RUN = "/api/v1/itgc/control-runs/{id}";
    static final String FINDINGS = "/api/v1/itgc/findings";
    static final String ACCESS_REVIEWS = "/api/v1/itgc/access-reviews";
    static final String ACCESS_REVIEW = "/api/v1/itgc/access-reviews/{id}";
    static final String ACCESS_DECISION = "/api/v1/itgc/access-reviews/{id}/accounts/{accountId}/decision";

    static final String EVIDENCE_PACKS = "/api/v1/itgc/evidence-packs";
    static final String EVIDENCE_PACK = "/api/v1/itgc/evidence-packs/{id}";
    static final String EVIDENCE_KEY = "/api/v1/itgc/evidence-packs/{id}/key-reveals";

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, ProblemDetailSecurityHandler problemHandler) {
        return http
                // Bearer tokens only: no session and no cookie a browser would send on its own, so no CSRF risk.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, SOD_MATRIX, CONTROLS, CONTROL_RUNS, CONTROL_RUN,
                                FINDINGS, EVIDENCE_PACKS, EVIDENCE_PACK)
                        .hasAnyAuthority(Roles.ITGC_REVIEWER, Roles.AUDIT_READ)
                        .requestMatchers(HttpMethod.POST, EVIDENCE_PACKS)
                        .hasAnyAuthority(Roles.ITGC_REVIEWER, Roles.AUDIT_READ)
                        .requestMatchers(HttpMethod.POST, EVIDENCE_KEY)
                        .hasAuthority(Roles.AUDIT_READ)
                        .requestMatchers(HttpMethod.GET, ACCESS_REVIEWS, ACCESS_REVIEW)
                        .hasAnyAuthority(Roles.ITGC_REVIEWER, Roles.INFOSEC_OFFICER, Roles.AUDIT_READ)
                        .requestMatchers(HttpMethod.POST, ACCESS_REVIEWS)
                        .hasAuthority(Roles.ITGC_REVIEWER)
                        .requestMatchers(HttpMethod.POST, ACCESS_DECISION)
                        .hasAnyAuthority(Roles.ITGC_REVIEWER, Roles.INFOSEC_OFFICER)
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
