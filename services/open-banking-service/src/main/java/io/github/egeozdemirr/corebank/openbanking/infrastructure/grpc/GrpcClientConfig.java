package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountInformationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentInitiationServiceGrpc;
import io.github.egeozdemirr.corebank.openbanking.infrastructure.context.RequestContext;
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
 * The internal APIs this service calls (application.yml), each over TLS trusting the development CA and with this
 * service's own service account token on every call (ADR-0013): account-service's on the channel
 * {@code account-service}, where the token's {@code ACCOUNT_LOOKUP} reaches the lookups only, and transfer-service's
 * payment initiation API on {@code transfer-service}, where its {@code PAYMENT_INITIATION} reaches two methods only
 * (ADR-0026). The token is attached to these two channels and sent to no other target.
 */
@Configuration
@EnableConfigurationProperties({AccountServiceProperties.class, TransferServiceProperties.class})
class GrpcClientConfig {

    static final String ACCOUNT_SERVICE_CHANNEL = "account-service";
    static final String TRANSFER_SERVICE_CHANNEL = "transfer-service";

    /**
     * One channel for both of account-service's APIs. The token interceptor is attached to this channel alone, so
     * the token is never sent to another gRPC target (ADR-0013).
     */
    @Bean
    ManagedChannel accountServiceChannel(GrpcChannelFactory channels, ServiceAccountTokenSupplier serviceAccountToken) {
        return channels.createChannel(ACCOUNT_SERVICE_CHANNEL, withToken(serviceAccountToken));
    }

    /** transfer-service's payment initiation API (ADR-0026), with the same token and the request's correlation id. */
    @Bean
    ManagedChannel transferServiceChannel(GrpcChannelFactory channels, ServiceAccountTokenSupplier serviceAccountToken,
                                          RequestContext requestContext) {
        return channels.createChannel(TRANSFER_SERVICE_CHANNEL, ChannelBuilderOptions.defaults()
                .withInterceptors(List.of(new BearerTokenAuthenticationInterceptor(serviceAccountToken),
                        new CorrelationIdClientInterceptor(requestContext))));
    }

    @Bean
    PaymentInitiationServiceGrpc.PaymentInitiationServiceBlockingStub paymentInitiation(
            ManagedChannel transferServiceChannel) {
        return PaymentInitiationServiceGrpc.newBlockingStub(transferServiceChannel);
    }

    private static ChannelBuilderOptions withToken(ServiceAccountTokenSupplier serviceAccountToken) {
        return ChannelBuilderOptions.defaults()
                .withInterceptors(List.of(new BearerTokenAuthenticationInterceptor(serviceAccountToken)));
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
