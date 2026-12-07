package io.github.egeozdemirr.corebank.gateway.infrastructure.security;

import org.springframework.boot.security.autoconfigure.actuate.web.reactive.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;

/**
 * The management endpoints (ADR-0018): health and Prometheus metrics are open without a token, every other actuator
 * path is denied. Spring Boot applies the application's filter chains to the management port as well, so without this
 * chain the gateway's deny-by-default rule would refuse the scrape. Access is limited by where the port listens: the
 * loopback interface locally, the platform's network rules in a container. The port is never a route.
 */
@Configuration
public class ManagementSecurityConfig {

    static final String[] OPEN_ENDPOINTS = {"health", "prometheus"};

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityWebFilterChain managementSecurity(ServerHttpSecurity http) {
        return http
                .securityMatcher(EndpointRequest.toAnyEndpoint())
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(exchanges -> exchanges
                        .matchers(EndpointRequest.to(OPEN_ENDPOINTS)).permitAll()
                        .anyExchange().denyAll())
                .build();
    }
}
