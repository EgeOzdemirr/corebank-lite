package io.github.egeozdemirr.corebank.gateway.infrastructure.routing;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Caps how long the routes' HTTP client keeps a DNS answer (ADR-0024). Reactor Netty's resolver keeps an answer for its
 * TTL, which Docker's DNS sets to ten minutes; a service container recreated with a new address would get the gateway's
 * requests at the old one, and fail, until then. A container platform's stable service addresses do not need this, and
 * it costs one lookup per service every few seconds.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ServiceAddressProperties.class)
public class ServiceAddressConfig {

    @Bean
    HttpClientCustomizer serviceAddressCacheLimit(ServiceAddressProperties properties) {
        return httpClient -> httpClient.resolver(resolver ->
                resolver.cacheMaxTimeToLive(properties.cacheMaxTimeToLive()));
    }
}
