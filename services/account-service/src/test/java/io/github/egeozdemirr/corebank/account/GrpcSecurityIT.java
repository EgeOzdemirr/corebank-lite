package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.TestCertificates;
import io.github.egeozdemirr.corebank.account.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.account.support.TestTokens;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountInformationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.FindCustomerAccountByIbanRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetAccountBalanceRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetCustomerAccountRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ListAccountEntriesRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.PostTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ReverseTransferRequest;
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
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;

/**
 * The internal gRPC API on its real network port (ADR-0013): TLS with the server certificate of
 * {@link TestCertificates#SERVICE}, and on every call an access token with the method's role: {@code LEDGER_POSTING}
 * for everything, {@code ACCOUNT_LOOKUP} for the two lookups only. A call that passes
 * both reaches the service, which answers NOT_FOUND for an unknown account; every other case stops before it.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, TestTokenConfiguration.class})
class GrpcSecurityIT {

    private static final String HOST = "localhost";
    private static final long SHUTDOWN_SECONDS = 5;
    /** Algorithm-valid synthetic IBAN of the synthetic bank code 99999 that no account has. */
    private static final String UNKNOWN_IBAN = "TR039999900000000000000999";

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

    /** open-banking-service's role reaches both lookups (ADR-0026): the service answers, not the security layer. */
    @Test
    void accountLookupToken_reachesTheLookups() {
        LedgerServiceGrpc.LedgerServiceBlockingStub ledger = ledger(trusting(TestCertificates.SERVICE),
                TestTokens.openBankingService());

        assertThat(statusOf(ledger)).isEqualTo(Status.Code.NOT_FOUND);
        assertThat(statusOf(() -> ledger.findCustomerAccountByIban(FindCustomerAccountByIbanRequest.newBuilder()
                .setIban(UNKNOWN_IBAN).build()))).isEqualTo(Status.Code.NOT_FOUND);
    }

    /** ACCOUNT_LOOKUP allows reading only: postings and reversals stop at the security layer. */
    @Test
    void accountLookupToken_cannotPostOrReverse() {
        LedgerServiceGrpc.LedgerServiceBlockingStub ledger = ledger(trusting(TestCertificates.SERVICE),
                TestTokens.openBankingService());

        assertThat(statusOf(() -> ledger.postTransfer(PostTransferRequest.getDefaultInstance())))
                .isEqualTo(Status.Code.PERMISSION_DENIED);
        assertThat(statusOf(() -> ledger.reverseTransfer(ReverseTransferRequest.getDefaultInstance())))
                .isEqualTo(Status.Code.PERMISSION_DENIED);
    }

    /** open-banking-service reads balances and entries (ADR-0026): unknown accounts pass security, then NOT_FOUND. */
    @Test
    void accountLookupToken_readsAccountInformation() {
        AccountInformationServiceGrpc.AccountInformationServiceBlockingStub information = accountInformation(
                trusting(TestCertificates.SERVICE), TestTokens.openBankingService());

        assertThat(statusOf(() -> information.getAccountBalance(unknownBalanceRequest())))
                .isEqualTo(Status.Code.NOT_FOUND);
        assertThat(statusOf(() -> information.listAccountEntries(unknownEntriesRequest())))
                .isEqualTo(Status.Code.NOT_FOUND);
    }

    /** transfer-service posts; it has no reason to read balances or entries, so LEDGER_POSTING does not reach them. */
    @Test
    void ledgerPostingToken_cannotReadAccountInformation() {
        AccountInformationServiceGrpc.AccountInformationServiceBlockingStub information = accountInformation(
                trusting(TestCertificates.SERVICE), TestTokens.serviceAccount());

        assertThat(statusOf(() -> information.getAccountBalance(unknownBalanceRequest())))
                .isEqualTo(Status.Code.PERMISSION_DENIED);
        assertThat(statusOf(() -> information.listAccountEntries(unknownEntriesRequest())))
                .isEqualTo(Status.Code.PERMISSION_DENIED);
    }

    /**
     * transfer-service's LEDGER_POSTING still reaches postings and reversals: an empty request passes the security
     * layer and is refused by the service as invalid.
     */
    @Test
    void serviceAccountToken_stillReachesPostingAndReversal() {
        LedgerServiceGrpc.LedgerServiceBlockingStub ledger = ledger(trusting(TestCertificates.SERVICE),
                TestTokens.serviceAccount());

        assertThat(statusOf(() -> ledger.postTransfer(PostTransferRequest.getDefaultInstance())))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(statusOf(() -> ledger.reverseTransfer(ReverseTransferRequest.getDefaultInstance())))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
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

    private AccountInformationServiceGrpc.AccountInformationServiceBlockingStub accountInformation(
            ChannelCredentials credentials, String token) {
        return AccountInformationServiceGrpc.newBlockingStub(channel(credentials))
                .withInterceptors(new BearerTokenAuthenticationInterceptor(token))
                .withDeadlineAfter(SHUTDOWN_SECONDS, TimeUnit.SECONDS);
    }

    private static GetAccountBalanceRequest unknownBalanceRequest() {
        return GetAccountBalanceRequest.newBuilder().setAccountId(UUID.randomUUID().toString()).build();
    }

    private static ListAccountEntriesRequest unknownEntriesRequest() {
        return ListAccountEntriesRequest.newBuilder().setAccountId(UUID.randomUUID().toString()).setSize(1).build();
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
        return statusOf(() -> ledger.withDeadlineAfter(SHUTDOWN_SECONDS, TimeUnit.SECONDS)
                .getCustomerAccount(unknownAccount));
    }

    private static Status.Code statusOf(ThrowingCallable call) {
        StatusRuntimeException failure = catchThrowableOfType(StatusRuntimeException.class, call);
        assertThat(failure).as("the call must fail").isNotNull();
        return failure.getStatus().getCode();
    }
}
