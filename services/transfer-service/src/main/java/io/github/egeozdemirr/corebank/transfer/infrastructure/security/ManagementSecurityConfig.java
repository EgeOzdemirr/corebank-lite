package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * The management endpoints (ADR-0018): health and Prometheus metrics are open without a token, every other actuator
 * path is denied. Spring Boot applies the application's filter chains to the management port as well, so without this
 * chain the API's deny-by-default rule would refuse the scrape. Access is limited by where the port listens: the
 * loopback interface locally, the platform's network rules in a container.
 */
@Configuration
public class ManagementSecurityConfig {

    static final String[] OPEN_ENDPOINTS = {"health", "prometheus"};

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain managementSecurity(HttpSecurity http) {
        return http
                .securityMatcher(EndpointRequest.toAnyEndpoint())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(EndpointRequest.to(OPEN_ENDPOINTS)).permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
