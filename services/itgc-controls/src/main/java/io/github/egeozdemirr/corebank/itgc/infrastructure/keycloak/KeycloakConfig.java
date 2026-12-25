package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import io.github.egeozdemirr.corebank.security.ServiceAccountToken;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The read-only client of Keycloak's admin API, with this service's own token (ADR-0033). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KeycloakProperties.class)
class KeycloakConfig {

    @Bean
    SourceReader keycloakAdminReader(ServiceAccountToken token, KeycloakProperties properties) {
        return SourceReader.of(properties.adminUri(), properties.requestTimeout(), token::value);
    }
}
