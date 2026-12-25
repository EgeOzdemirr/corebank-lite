package io.github.egeozdemirr.corebank.itgc.infrastructure.operations;

import io.github.egeozdemirr.corebank.itgc.domain.operations.ReconciliationPolicy;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import io.github.egeozdemirr.corebank.security.ServiceAccountToken;
import io.github.egeozdemirr.corebank.security.ServiceTokenProperties;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

/**
 * The read-only client of P1's services, through the gateway like everybody else (ADR-0015). Its token is asked for
 * without the scope of Keycloak's admin API, so a service that leaks it does not open the user directory (ADR-0033).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OperationsProperties.class)
class OperationsConfig {

    @Bean
    ReconciliationPolicy reconciliationPolicy(OperationsProperties properties) {
        return new ReconciliationPolicy(properties.reconciliationWithin());
    }

    @Bean
    GatewayReader gatewayReader(OperationsProperties properties, ServiceTokenProperties tokenProperties,
                                ClientRegistrationRepository registrations,
                                OAuth2AuthorizedClientService authorizedClients, Clock clock) {
        ServiceAccountToken token = ServiceAccountToken.create(registrations, authorizedClients,
                new ServiceTokenProperties(properties.tokenRegistration(), tokenProperties.requestTimeout(),
                        tokenProperties.refreshBeforeExpiry()), clock);
        return new GatewayReader(
                SourceReader.of(properties.gatewayUri(), properties.requestTimeout(), token::value));
    }
}
