package io.github.egeozdemirr.corebank.security;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/**
 * What every servlet service's HTTP API shares (ADR-0012, ADR-0018): the access token check, the problem details of a
 * missing or refused token, and the management endpoints' own filter chain. Each service keeps its own rules of who
 * may call which endpoint and its own token converter.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(TokenProperties.class)
public class ResourceServerAutoConfiguration {

    /** The management endpoints open without a token; every other actuator path is denied. */
    static final String[] OPEN_ENDPOINTS = {"health", "prometheus"};

    /**
     * Keys are fetched from the realm on first use and cached, so the service starts while Keycloak is down. A test
     * replaces the decoder with one that trusts its own key and keeps {@link TokenRules}.
     */
    @Bean
    @ConditionalOnMissingBean
    JwtDecoder jwtDecoder(TokenProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri().toString()).build();
        decoder.setJwtValidator(TokenRules.validator(properties));
        return decoder;
    }

    @Bean
    @ConditionalOnMissingBean
    ProblemDetailSecurityHandler problemDetailSecurityHandler(JsonMapper jsonMapper) {
        return new ProblemDetailSecurityHandler(jsonMapper);
    }

    /**
     * The management endpoints (ADR-0018): health and Prometheus metrics are open without a token, every other
     * actuator path is denied. Spring Boot applies the application's filter chains to the management port as well, so
     * without this chain the API's deny-by-default rule would refuse the scrape. Access is limited by where the port
     * listens: the loopback interface locally, the platform's network rules in a container.
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain managementSecurity(HttpSecurity http) {
        return http
                .securityMatcher(EndpointRequest.toAnyEndpoint())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(EndpointRequest.to(OPEN_ENDPOINTS)).permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
