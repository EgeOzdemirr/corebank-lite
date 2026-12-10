package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import static org.springframework.security.authorization.AuthorizationManagers.allOf;
import static org.springframework.security.authorization.AuthorizationManagers.not;

import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Who may call which HTTP endpoint (ADR-0012). Creating a transfer needs {@code TRANSFER_CREATE}, requesting its
 * reversal {@code TRANSFER_REVERSE}, deciding either {@code TRANSFER_APPROVE}; reading one needs any valid token, and
 * the use case then hides transfers and reversals the caller may not see. Which source account a customer may debit,
 * and that a checker is not the maker, the use cases decide. Anything not listed is denied. The rules run before the
 * idempotency check, so a refused request claims no key.
 */
@Configuration
public class SecurityConfig {

    static final String TRANSFERS = "/api/v1/transfers";
    private static final String REVERSALS = TRANSFERS + "/*/reversals";
    /** Reversals of all transfers: the reviewers' queue. */
    private static final String REVERSAL_QUEUE = "/api/v1/reversals";
    private static final String[] DECISIONS = {TRANSFERS + "/*/approval", TRANSFERS + "/*/rejection",
        REVERSALS + "/*/approval", REVERSALS + "/*/rejection"};
    private static final String[] API_DOCUMENTATION = {"/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"};
    /**
     * The service account that relays open banking payments uses the payment initiation API only (ADR-0026): its
     * token is refused here even if it were given a person's role by mistake.
     */
    private static final AuthorizationManager<RequestAuthorizationContext> NOT_A_PAYMENT_RELAY =
            not(AuthorityAuthorizationManager.hasAuthority(Roles.PAYMENT_INITIATION));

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
                    requests.requestMatchers(HttpMethod.POST, TRANSFERS).access(person(Roles.TRANSFER_CREATE))
                            .requestMatchers(HttpMethod.POST, REVERSALS).access(person(Roles.TRANSFER_REVERSE))
                            .requestMatchers(HttpMethod.POST, DECISIONS).access(person(Roles.TRANSFER_APPROVE))
                            .requestMatchers(HttpMethod.GET, REVERSAL_QUEUE)
                            .access(person(Roles.TRANSFER_APPROVE, Roles.TRANSFER_REVERSE))
                            // The use cases limit a list or a read to what the requester may see: a single
                            // reversal only to reviewers, answering anyone else with 404.
                            .requestMatchers(HttpMethod.GET, TRANSFERS, TRANSFERS + "/*", REVERSALS + "/*")
                            .access(allOf(AuthenticatedAuthorizationManager.authenticated(), NOT_A_PAYMENT_RELAY))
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

    /** One of {@code roles}, held by a person's token, not by the payment relay's. */
    private static AuthorizationManager<RequestAuthorizationContext> person(String... roles) {
        return allOf(AuthorityAuthorizationManager.hasAnyAuthority(roles), NOT_A_PAYMENT_RELAY);
    }
}
