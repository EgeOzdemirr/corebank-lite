package io.github.egeozdemirr.corebank.transfer.infrastructure.grpc;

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
 * The stub of account-service's internal ledger API, on the channel {@code account-service} (application.yml): TLS
 * trusting the CA of the {@code grpc-account-service} bundle, and the service account token of libs/security on every
 * call (ADR-0013). The token interceptor belongs to this channel alone, so the token can never reach another gRPC
 * target.
 */
@Configuration
@EnableConfigurationProperties(AccountServiceProperties.class)
class GrpcClientConfig {

    static final String ACCOUNT_SERVICE_CHANNEL = "account-service";

    @Bean
    LedgerServiceGrpc.LedgerServiceBlockingStub ledgerService(GrpcChannelFactory channels,
                                                              ServiceAccountTokenSupplier serviceAccountToken) {
        ChannelBuilderOptions withToken = ChannelBuilderOptions.defaults()
                .withInterceptors(List.of(new BearerTokenAuthenticationInterceptor(serviceAccountToken)));
        return LedgerServiceGrpc.newBlockingStub(channels.createChannel(ACCOUNT_SERVICE_CHANNEL, withToken));
    }
}
