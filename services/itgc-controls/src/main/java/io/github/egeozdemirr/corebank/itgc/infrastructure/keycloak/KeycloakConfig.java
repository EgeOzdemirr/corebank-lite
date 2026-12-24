package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import io.github.egeozdemirr.corebank.security.ServiceAccountToken;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** The read-only client of Keycloak's admin API, with this service's own token (ADR-0033). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KeycloakProperties.class)
class KeycloakConfig {

    @Bean
    KeycloakAdminReader keycloakAdminReader(ServiceAccountToken token, KeycloakProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.requestTimeout());
        requestFactory.setReadTimeout(properties.requestTimeout());
        return new KeycloakAdminReader(RestClient.builder().baseUrl(properties.adminUri().toString())
                .requestFactory(requestFactory).build(), token::value);
    }
}
