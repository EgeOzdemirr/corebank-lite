package io.github.egeozdemirr.corebank.audit.infrastructure.identity;

import io.github.egeozdemirr.corebank.audit.application.IdentityEventRules;
import io.github.egeozdemirr.corebank.security.ServiceAccountToken;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** The read-only client of Keycloak's admin API, with this service's own token (ADR-0035). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IdentityEventProperties.class)
class IdentityEventConfig {

    @Bean
    IdentityEventRules identityEventRules(IdentityEventProperties properties) {
        return new IdentityEventRules(properties.pageSize(), properties.overlap(), properties.keptFor());
    }

    @Bean
    KeycloakAdminReader keycloakAdminReader(ServiceAccountToken token, IdentityEventProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.requestTimeout());
        requestFactory.setReadTimeout(properties.requestTimeout());
        return new KeycloakAdminReader(RestClient.builder().baseUrl(properties.adminUri().toString())
                .requestFactory(requestFactory), token::value);
    }
}
