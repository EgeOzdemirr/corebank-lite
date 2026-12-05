package io.github.egeozdemirr.corebank.transfer.infrastructure.grpc;

import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.ChannelBuilderOptions;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

/**
 * The stub of account-service's internal ledger API, on the channel {@code account-service} (application.yml): TLS
 * trusting the CA of the {@code grpc-account-service} bundle, and the service account token on every call
 * (ADR-0013). The token interceptor belongs to this channel alone, so the token can never reach another gRPC target.
 */
@Configuration
@EnableConfigurationProperties({AccountServiceProperties.class, ServiceTokenProperties.class})
class GrpcClientConfig {

    static final String ACCOUNT_SERVICE_CHANNEL = "account-service";

    /** Where the service account's current token is kept between calls. */
    @Bean
    OAuth2AuthorizedClientService serviceAccountTokens(ClientRegistrationRepository registrations) {
        return new InMemoryOAuth2AuthorizedClientService(registrations);
    }

    /**
     * The application clock decides when the cached token is due. It must be wall-clock time, as Spring Security
     * stamps the token's expiry from the system clock; in production the application clock is the system clock.
     */
    @Bean
    ServiceAccountTokenSupplier serviceAccountToken(ClientRegistrationRepository registrations,
                                                    OAuth2AuthorizedClientService serviceAccountTokens,
                                                    ServiceTokenProperties properties, Clock clock) {
        return ServiceAccountTokenSupplier.create(registrations, serviceAccountTokens, properties, clock);
    }

    @Bean
    LedgerServiceGrpc.LedgerServiceBlockingStub ledgerService(GrpcChannelFactory channels,
                                                              ServiceAccountTokenSupplier serviceAccountToken) {
        ChannelBuilderOptions withToken = ChannelBuilderOptions.defaults()
                .withInterceptors(List.of(new BearerTokenAuthenticationInterceptor(serviceAccountToken)));
        return LedgerServiceGrpc.newBlockingStub(channels.createChannel(ACCOUNT_SERVICE_CHANNEL, withToken));
    }
}
