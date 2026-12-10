package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountInformationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.github.egeozdemirr.corebank.security.ServiceAccountTokenSupplier;
import io.grpc.ManagedChannel;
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

    /**
     * One channel for both of account-service's APIs. The token interceptor is attached to this channel alone, so
     * the token is never sent to another gRPC target (ADR-0013).
     */
    @Bean
    ManagedChannel accountServiceChannel(GrpcChannelFactory channels, ServiceAccountTokenSupplier serviceAccountToken) {
        ChannelBuilderOptions withToken = ChannelBuilderOptions.defaults()
                .withInterceptors(List.of(new BearerTokenAuthenticationInterceptor(serviceAccountToken)));
        return channels.createChannel(ACCOUNT_SERVICE_CHANNEL, withToken);
    }

    @Bean
    LedgerServiceGrpc.LedgerServiceBlockingStub accountLookups(ManagedChannel accountServiceChannel) {
        return LedgerServiceGrpc.newBlockingStub(accountServiceChannel);
    }

    /** Balances and ledger lines (ADR-0026), with the same lookup-only token. */
    @Bean
    AccountInformationServiceGrpc.AccountInformationServiceBlockingStub accountInformation(
            ManagedChannel accountServiceChannel) {
        return AccountInformationServiceGrpc.newBlockingStub(accountServiceChannel);
    }
}
