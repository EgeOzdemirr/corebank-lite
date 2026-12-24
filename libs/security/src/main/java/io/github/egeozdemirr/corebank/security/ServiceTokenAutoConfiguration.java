package io.github.egeozdemirr.corebank.security;

import java.time.Clock;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.interceptor.security.TokenSupplier;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

/**
 * The service account token of a service that calls another system with its own rights (ADR-0013), for the services
 * that set {@code corebank.security.service-token.registration-id}. The service puts the token on its own calls, so it
 * never reaches another target.
 */
@AutoConfiguration
@ConditionalOnClass(ClientRegistrationRepository.class)
@ConditionalOnProperty(prefix = ServiceTokenProperties.PREFIX, name = "registration-id")
@EnableConfigurationProperties(ServiceTokenProperties.class)
public class ServiceTokenAutoConfiguration {

    /**
     * The token is kept between calls in the authorized client service Spring Boot creates for the client
     * registrations (in memory). The application clock decides when it is due; it must be wall-clock time, as Spring
     * Security stamps the token's expiry from the system clock, and in production it is.
     */
    @Bean
    ServiceAccountToken serviceAccountToken(ClientRegistrationRepository registrations,
                                            OAuth2AuthorizedClientService authorizedClients,
                                            ServiceTokenProperties properties, Clock clock) {
        return ServiceAccountToken.create(registrations, authorizedClients, properties, clock);
    }

    /** For the services that call an internal gRPC API; one that only reads over HTTP has no gRPC on its class path. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(TokenSupplier.class)
    static class GrpcCallConfiguration {

        @Bean
        ServiceAccountTokenSupplier serviceAccountTokenSupplier(ServiceAccountToken serviceAccountToken,
                                                                ServiceTokenProperties properties) {
            return new ServiceAccountTokenSupplier(serviceAccountToken, properties.registrationId());
        }
    }
}
