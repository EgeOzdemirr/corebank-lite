package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.TestCertificates;
import io.github.egeozdemirr.corebank.account.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.account.support.TestTokens;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetCustomerAccountRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.grpc.ChannelCredentials;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.TlsChannelCredentials;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;

/**
 * The internal gRPC API on its real network port (ADR-0013): TLS with the server certificate of
 * {@link TestCertificates#SERVICE}, and an access token with {@code LEDGER_POSTING} on every call. A call that passes
 * both reaches the service, which answers NOT_FOUND for an unknown account; every other case stops before it.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, TestTokenConfiguration.class})
class GrpcSecurityIT {

    private static final String HOST = "localhost";
    private static final long SHUTDOWN_SECONDS = 5;

    @LocalGrpcServerPort
    private int port;

    private final List<ManagedChannel> channels = new ArrayList<>();

    @AfterEach
    void closeChannels() throws InterruptedException {
        for (ManagedChannel channel : channels) {
            channel.shutdownNow().awaitTermination(SHUTDOWN_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    void serviceAccountTokenOverTls_reachesTheService() {
        assertThat(statusOf(ledger(trusting(TestCertificates.SERVICE), TestTokens.serviceAccount())))
                .isEqualTo(Status.Code.NOT_FOUND);
    }

    @Test
    void callWithoutToken_isUnauthenticated() {
        assertThat(statusOf(LedgerServiceGrpc.newBlockingStub(channel(trusting(TestCertificates.SERVICE)))))
                .isEqualTo(Status.Code.UNAUTHENTICATED);
    }

    /** A valid token of any user other than the service account: the role is missing. */
    @Test
    void tokenWithoutLedgerPosting_isPermissionDenied() {
        String accountAdministrator = TestTokens.accountAdministrator();

        assertThat(statusOf(ledger(trusting(TestCertificates.SERVICE), accountAdministrator)))
                .isEqualTo(Status.Code.PERMISSION_DENIED);
    }

    @Test
    void tokensThatFailValidation_areUnauthenticated() {
        ChannelCredentials tls = trusting(TestCertificates.SERVICE);
        String forAnotherService = TestTokens.forUser(TestTokens.SERVICE_ACCOUNT_USER).roles("LEDGER_POSTING")
                .audience("transfer-service").sign();
        String signedByStranger = TestTokens.forUser(TestTokens.SERVICE_ACCOUNT_USER).roles("LEDGER_POSTING")
                .signedByStranger().sign();
        String systemSubject = TestTokens.forUser("system:posting-recovery").roles("LEDGER_POSTING").sign();

        assertThat(statusOf(ledger(tls, forAnotherService))).isEqualTo(Status.Code.UNAUTHENTICATED);
        assertThat(statusOf(ledger(tls, signedByStranger))).isEqualTo(Status.Code.UNAUTHENTICATED);
        assertThat(statusOf(ledger(tls, systemSubject))).isEqualTo(Status.Code.UNAUTHENTICATED);
    }

    /** The server speaks only TLS: a plaintext client never gets as far as sending its token. */
    @Test
    void plaintextClient_cannotConnect() {
        assertThat(statusOf(ledger(InsecureChannelCredentials.create(), TestTokens.serviceAccount())))
                .isEqualTo(Status.Code.UNAVAILABLE);
    }

    @Test
    void clientThatDoesNotTrustTheServersCa_cannotConnect() {
        ChannelCredentials otherCa = trusting(TestCertificates.issue("some other CA"));

        assertThat(statusOf(ledger(otherCa, TestTokens.serviceAccount()))).isEqualTo(Status.Code.UNAVAILABLE);
    }

    private LedgerServiceGrpc.LedgerServiceBlockingStub ledger(ChannelCredentials credentials, String token) {
        return LedgerServiceGrpc.newBlockingStub(channel(credentials))
                .withInterceptors(new BearerTokenAuthenticationInterceptor(token));
    }

    private ManagedChannel channel(ChannelCredentials credentials) {
        ManagedChannel channel = Grpc.newChannelBuilderForAddress(HOST, port, credentials).build();
        channels.add(channel);
        return channel;
    }

    private static ChannelCredentials trusting(TestCertificates certificates) {
        try {
            return TlsChannelCredentials.newBuilder()
                    .trustManager(new ByteArrayInputStream(certificates.caCertificate()
                            .getBytes(StandardCharsets.US_ASCII)))
                    .build();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static Status.Code statusOf(LedgerServiceGrpc.LedgerServiceBlockingStub ledger) {
        GetCustomerAccountRequest unknownAccount = GetCustomerAccountRequest.newBuilder()
                .setAccountId(UUID.randomUUID().toString()).build();
        StatusRuntimeException failure = catchThrowableOfType(StatusRuntimeException.class,
                () -> ledger.withDeadlineAfter(SHUTDOWN_SECONDS, TimeUnit.SECONDS).getCustomerAccount(unknownAccount));
        assertThat(failure).as("the call must fail").isNotNull();
        return failure.getStatus().getCode();
    }
}
