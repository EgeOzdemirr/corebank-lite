package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.rpc.ErrorInfo;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.GetPaymentTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.InitiatePaymentRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentAmount;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentInitiationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransfer;
import io.github.egeozdemirr.corebank.contracts.grpc.transfers.v1.PaymentTransferStatus;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.support.FakeAccountServiceConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService;
import io.github.egeozdemirr.corebank.transfer.support.OutboxMessages;
import io.github.egeozdemirr.corebank.transfer.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.TestCertificates;
import io.github.egeozdemirr.corebank.transfer.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import io.grpc.ChannelCredentials;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.TlsChannelCredentials;
import io.grpc.protobuf.StatusProto;
import io.grpc.stub.MetadataUtils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The payment initiation API on its real network port (ADR-0026): TLS with the server certificate of
 * {@link TestCertificates#SERVICE}, and only a token with {@code PAYMENT_INITIATION} gets in (ADR-0013). A relayed
 * payment is an ordinary transfer of the customer: ownership, limits and maker-checker apply, and the relaying
 * service is recorded. The fake account-service runs on the same server; transfer-service reaches it over TLS too.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, FakeAccountServiceConfiguration.class, TestTokenConfiguration.class})
class PaymentInitiationGrpcIT {

    private static final String HOST = "localhost";
    private static final int PORT = freePort();
    private static final long DEADLINE_SECONDS = 10;
    private static final String CUSTOMER_USER = "customer-user-1";
    private static final String DOMAIN = "transfer-service";
    private static final Metadata.Key<String> CORRELATION_ID =
            Metadata.Key.of("x-correlation-id", Metadata.ASCII_STRING_MARSHALLER);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.grpc.server.port", () -> PORT);
        registry.add("spring.grpc.client.channel.account-service.target", () -> "static://" + HOST + ":" + PORT);
    }

    @Autowired
    private FakeLedgerService accountService;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private FieldCipher cipher;

    @Autowired
    private JsonMapper jsonMapper;

    private final List<ManagedChannel> channels = new ArrayList<>();
    private String debtorAccountId;

    @BeforeEach
    void accounts() {
        accountService.reset();
        debtorAccountId = UUID.randomUUID().toString();
        accountService.addAccount(debtorAccountId, TestTransfers.SOURCE_IBAN, "TRY", true);
        accountService.addAccount(UUID.randomUUID().toString(), TestTransfers.TARGET_IBAN, "TRY", true);
    }

    @AfterEach
    void closeChannels() throws InterruptedException {
        for (ManagedChannel channel : channels) {
            channel.shutdownNow().awaitTermination(DEADLINE_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    void relayedPayment_isTheCustomersOpenBankingTransfer_withTheRelayRecorded() {
        PaymentTransfer transfer = relay().initiatePayment(payment(UUID.randomUUID(), "100.00"));

        assertThat(transfer.getStatus()).isEqualTo(PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_POSTED);
        assertThat(transfer.getFailureReason()).isEmpty();
        Map<String, Object> row = jdbcClient.sql("""
                SELECT channel, maker_user_id, initiating_client FROM transfer WHERE id = :id""")
                .param("id", UUID.fromString(transfer.getTransferId())).query().singleRow();
        assertThat(row).containsEntry("channel", "OPEN_BANKING")
                .containsEntry("maker_user_id", CUSTOMER_USER)
                .containsEntry("initiating_client", TestTokens.RELAY_CLIENT);
    }

    /** The customer acted and the relay's correlation id follows the payment into every event (ADR-0019, ADR-0026). */
    @Test
    void relayedPaymentsEvents_nameTheCustomerAndCarryTheRelaysCorrelationId() {
        Metadata correlation = new Metadata();
        correlation.put(CORRELATION_ID, "trace-relay-1");

        PaymentTransfer transfer = relay().withInterceptors(MetadataUtils.newAttachHeadersInterceptor(correlation))
                .initiatePayment(payment(UUID.randomUUID(), "100.00"));

        List<Map<String, Object>> events = new OutboxMessages(jdbcClient, cipher)
                .rowsOf(UUID.fromString(transfer.getTransferId()));
        assertThat(events).hasSize(3).allSatisfy(row -> {
            JsonNode event = jsonMapper.readTree((String) row.get("payload"));
            assertThat(event.get("actorUserId").asString()).isEqualTo(CUSTOMER_USER);
            assertThat(event.get("correlationId").asString()).isEqualTo("trace-relay-1");
            assertThat(event.get("payload").get("makerUserId").asString()).isEqualTo(CUSTOMER_USER);
            assertThat(event.get("payload").get("initiatingClientId").asString()).isEqualTo(TestTokens.RELAY_CLIENT);
        });
    }

    @Test
    void paymentAboveTheThreshold_waitsForAChecker_andIsReadBack() {
        PaymentTransfer pending = relay().initiatePayment(payment(UUID.randomUUID(), "50000.01"));

        assertThat(pending.getStatus()).isEqualTo(PaymentTransferStatus.PAYMENT_TRANSFER_STATUS_PENDING_APPROVAL);
        assertThat(relay().getPaymentTransfer(GetPaymentTransferRequest.newBuilder()
                .setTransferId(pending.getTransferId()).build())).isEqualTo(pending);
        assertThat(accountService.postingRequests()).isEmpty();
    }

    @Test
    void sameCallAgain_returnsTheFirstTransfer() {
        InitiatePaymentRequest payment = payment(UUID.randomUUID(), "10.00");

        PaymentTransfer first = relay().initiatePayment(payment);

        assertThat(relay().initiatePayment(payment).getTransferId()).isEqualTo(first.getTransferId());
        assertThat(accountService.postingRequests()).hasSize(1);
    }

    /** transfer-service checks the debtor account against the customer itself (ADR-0026). */
    @Test
    void debtorAccountOfAnotherCustomer_isPermissionDeniedWithTheReason() {
        String foreignAccount = UUID.randomUUID().toString();
        accountService.addAccount(foreignAccount, "TR269999900000000000000003", "TRY", true,
                TestTokens.OTHER_CUSTOMER.toString());
        InitiatePaymentRequest fromForeignAccount = payment(UUID.randomUUID(), "10.00").toBuilder()
                .setDebtorAccountId(foreignAccount).build();

        StatusRuntimeException refused = failure(() -> relay().initiatePayment(fromForeignAccount));

        assertThat(refused.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED);
        assertThat(errorInfo(refused).getReason()).isEqualTo("SOURCE_ACCOUNT_NOT_OWNED");
        assertThat(errorInfo(refused).getDomain()).isEqualTo(DOMAIN);
    }

    @Test
    void dailyLimit_isADefiniteRejectionWithTheReason() {
        relay().initiatePayment(payment(UUID.randomUUID(), "100000.00"));
        relay().initiatePayment(payment(UUID.randomUUID(), "100000.00"));

        StatusRuntimeException refused = failure(() -> relay().initiatePayment(payment(UUID.randomUUID(),
                "50000.01")));

        assertThat(refused.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
        assertThat(errorInfo(refused).getReason()).isEqualTo("DAILY_LIMIT_EXCEEDED");
    }

    @Test
    void unreadableRequest_isInvalidArgument() {
        StatusRuntimeException refused = failure(() -> relay().initiatePayment(payment(UUID.randomUUID(), "10.00")
                .toBuilder().setPaymentId("not-a-uuid").build()));

        assertThat(refused.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(errorInfo(refused).getReason()).isEqualTo("INVALID_REQUEST");
    }

    @Test
    void unknownTransfer_isNotFound() {
        StatusRuntimeException refused = failure(() -> relay().getPaymentTransfer(GetPaymentTransferRequest
                .newBuilder().setTransferId(UUID.randomUUID().toString()).build()));

        assertThat(refused.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND);
    }

    @Test
    void callWithoutToken_isUnauthenticated() {
        PaymentInitiationServiceGrpc.PaymentInitiationServiceBlockingStub anonymous =
                PaymentInitiationServiceGrpc.newBlockingStub(channel(trustingTheServer()))
                        .withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS);

        assertThat(statusOf(() -> anonymous.initiatePayment(payment(UUID.randomUUID(), "10.00"))))
                .isEqualTo(Status.Code.UNAUTHENTICATED);
    }

    /** Only PAYMENT_INITIATION opens the API: other services' roles and a customer's own token do not. */
    @Test
    void tokensWithoutPaymentInitiation_arePermissionDenied() {
        String accountLookup = TestTokens.forServiceAccount(TestTokens.RELAY_CLIENT).roles("ACCOUNT_LOOKUP").sign();
        String ledgerPosting = TestTokens.forServiceAccount("transfer-service").roles("LEDGER_POSTING").sign();
        String customer = TestTokens.forUser(CUSTOMER_USER).authorizedParty("corebank-cli").roles("TRANSFER_CREATE")
                .customerId(TestTokens.CUSTOMER.toString()).sign();

        for (String token : List.of(accountLookup, ledgerPosting, customer)) {
            assertThat(statusOf(() -> stub(token).initiatePayment(payment(UUID.randomUUID(), "10.00"))))
                    .isEqualTo(Status.Code.PERMISSION_DENIED);
            assertThat(statusOf(() -> stub(token).getPaymentTransfer(GetPaymentTransferRequest.newBuilder()
                    .setTransferId(UUID.randomUUID().toString()).build())))
                    .isEqualTo(Status.Code.PERMISSION_DENIED);
        }
        assertThat(accountService.postingRequests()).isEmpty();
    }

    @Test
    void tokensThatFailValidation_areUnauthenticated() {
        String withoutClient = TestTokens.forUser(UUID.randomUUID().toString()).roles("PAYMENT_INITIATION").sign();
        String forAnotherService = TestTokens.forServiceAccount(TestTokens.RELAY_CLIENT).roles("PAYMENT_INITIATION")
                .audience("account-service").sign();
        String signedByStranger = TestTokens.forServiceAccount(TestTokens.RELAY_CLIENT).roles("PAYMENT_INITIATION")
                .signedByStranger().sign();

        for (String token : List.of(withoutClient, forAnotherService, signedByStranger)) {
            assertThat(statusOf(() -> stub(token).initiatePayment(payment(UUID.randomUUID(), "10.00"))))
                    .isEqualTo(Status.Code.UNAUTHENTICATED);
        }
    }

    /** The server speaks only TLS: a plaintext client never gets as far as sending its token. */
    @Test
    void plaintextClient_cannotConnect() {
        PaymentInitiationServiceGrpc.PaymentInitiationServiceBlockingStub plaintext =
                PaymentInitiationServiceGrpc.newBlockingStub(channel(InsecureChannelCredentials.create()))
                        .withInterceptors(new BearerTokenAuthenticationInterceptor(TestTokens.relay()))
                        .withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS);

        assertThat(statusOf(() -> plaintext.initiatePayment(payment(UUID.randomUUID(), "10.00"))))
                .isEqualTo(Status.Code.UNAVAILABLE);
    }

    private InitiatePaymentRequest payment(UUID paymentId, String amount) {
        return InitiatePaymentRequest.newBuilder()
                .setPaymentId(paymentId.toString())
                .setCustomerUserId(CUSTOMER_USER)
                .setCustomerId(TestTokens.CUSTOMER.toString())
                .setDebtorAccountId(debtorAccountId)
                .setCreditorIban(TestTransfers.TARGET_IBAN)
                .setCreditorName(TestTransfers.BENEFICIARY_NAME)
                .setAmount(PaymentAmount.newBuilder().setAmount(amount).setCurrency("TRY"))
                .build();
    }

    private PaymentInitiationServiceGrpc.PaymentInitiationServiceBlockingStub relay() {
        return stub(TestTokens.relay());
    }

    private PaymentInitiationServiceGrpc.PaymentInitiationServiceBlockingStub stub(String token) {
        return PaymentInitiationServiceGrpc.newBlockingStub(channel(trustingTheServer()))
                .withInterceptors(new BearerTokenAuthenticationInterceptor(token))
                .withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS);
    }

    private ManagedChannel channel(ChannelCredentials credentials) {
        ManagedChannel channel = Grpc.newChannelBuilderForAddress(HOST, PORT, credentials).build();
        channels.add(channel);
        return channel;
    }

    private static ChannelCredentials trustingTheServer() {
        try {
            return TlsChannelCredentials.newBuilder()
                    .trustManager(new ByteArrayInputStream(TestCertificates.SERVICE.caCertificate()
                            .getBytes(StandardCharsets.US_ASCII)))
                    .build();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static Status.Code statusOf(ThrowingCallable call) {
        return failure(call).getStatus().getCode();
    }

    private static StatusRuntimeException failure(ThrowingCallable call) {
        StatusRuntimeException failure = catchThrowableOfType(StatusRuntimeException.class, call);
        assertThat(failure).as("the call must fail").isNotNull();
        return failure;
    }

    private static ErrorInfo errorInfo(StatusRuntimeException failure) {
        try {
            return StatusProto.fromThrowable(failure).getDetails(0).unpack(ErrorInfo.class);
        } catch (InvalidProtocolBufferException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** The client's target names the port in its properties, so the port is chosen before the context starts. */
    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
