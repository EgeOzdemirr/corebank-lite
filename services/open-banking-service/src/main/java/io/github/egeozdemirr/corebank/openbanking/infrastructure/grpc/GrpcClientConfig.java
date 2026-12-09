package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.github.egeozdemirr.corebank.security.ServiceAccountTokenSupplier;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.ChannelBuilderOptions;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;

/**
 * account-service's internal API on the channel {@code account-service} (application.yml): TLS trusting the
 * development CA, and on every call this service's own service account token, which carries {@code ACCOUNT_LOOKUP}
 * and so reaches the lookups only (ADR-0013). The token belongs to this channel alone.
 */
@Configuration
@EnableConfigurationProperties(AccountServiceProperties.class)
class GrpcClientConfig {

    static final String ACCOUNT_SERVICE_CHANNEL = "account-service";

    @Bean
    LedgerServiceGrpc.LedgerServiceBlockingStub accountLookups(GrpcChannelFactory channels,
                                                               ServiceAccountTokenSupplier serviceAccountToken) {
        ChannelBuilderOptions withToken = ChannelBuilderOptions.defaults()
                .withInterceptors(List.of(new BearerTokenAuthenticationInterceptor(serviceAccountToken)));
        return LedgerServiceGrpc.newBlockingStub(channels.createChannel(ACCOUNT_SERVICE_CHANNEL, withToken));
    }
}
