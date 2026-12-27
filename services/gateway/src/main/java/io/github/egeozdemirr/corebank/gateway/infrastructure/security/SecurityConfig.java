package io.github.egeozdemirr.corebank.gateway.infrastructure.security;

import io.github.egeozdemirr.corebank.gateway.infrastructure.refusal.RequesterFilter;
import io.github.egeozdemirr.corebank.gateway.infrastructure.routing.RoutesConfig;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;

/**
 * Every routed request needs a valid access token for the gateway (ADR-0015); anything else is denied. Roles are the
 * services' business: they validate the token again and check their own audience and roles (ADR-0012). This filter
 * chain runs before the routes, so a request without a valid token never reaches the rate limiter.
 */
@Configuration
@EnableConfigurationProperties(TokenProperties.class)
public class SecurityConfig {

    @Bean
    SecurityWebFilterChain gatewaySecurity(ServerHttpSecurity http, SubjectTokenConverter tokenConverter,
                                           ProblemDetailSecurityHandler problemHandler) {
        return http
                // Bearer tokens only: no session and no cookie a browser would send on its own, so no CSRF risk.
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(RoutesConfig.ROUTED_PATHS.toArray(String[]::new)).authenticated()
                        .anyExchange().denyAll())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(tokenConverter))
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                // Right after the token check, so that a refusal further down the chain knows whose it is (ADR-0036).
                .addFilterAfter(new RequesterFilter(), SecurityWebFiltersOrder.SECURITY_CONTEXT_SERVER_WEB_EXCHANGE)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .build();
    }

    /** Keys are fetched from the realm on first use and cached, so the gateway starts while Keycloak is down. */
    @Bean
    ReactiveJwtDecoder jwtDecoder(TokenProperties properties) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
                .withJwkSetUri(properties.jwkSetUri().toString()).build();
        decoder.setJwtValidator(TokenRules.validator(properties));
        return decoder;
    }
}
