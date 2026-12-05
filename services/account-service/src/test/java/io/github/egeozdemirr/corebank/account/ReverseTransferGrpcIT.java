package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.rpc.ErrorInfo;
import io.github.egeozdemirr.corebank.account.application.OpenAccountCommand;
import io.github.egeozdemirr.corebank.account.application.OpenAccountService;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.account.domain.account.HolderName;
import io.github.egeozdemirr.corebank.account.domain.identity.Tckn;
import io.github.egeozdemirr.corebank.account.infrastructure.context.AuthenticatedActorExtension;
import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.ServiceAccountTokenConfiguration;
import io.github.egeozdemirr.corebank.account.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.MonetaryAmount;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.PostTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ReverseTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ReverseTransferResponse;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.protobuf.StatusProto;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.grpc.client.ImportGrpcClients;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The compensating reversal end to end: generated stub, in-process transport, service and PostgreSQL (ADR-0009). */
@SpringBootTest
@ExtendWith(AuthenticatedActorExtension.class)
@AutoConfigureTestGrpcTransport
@ImportGrpcClients(types = LedgerServiceGrpc.LedgerServiceBlockingStub.class)
@Import({PostgresContainerConfiguration.class, ServiceAccountTokenConfiguration.class,
    TestTokenConfiguration.class})
class ReverseTransferGrpcIT {

    private static final int PARALLEL_REVERSALS = 8;

    @Autowired
    private LedgerServiceGrpc.LedgerServiceBlockingStub ledger;

    @Autowired
    private OpenAccountService openAccountService;

    @Autowired
    private JdbcClient jdbcClient;

    private Account payer;
    private Account payee;
    private UUID transferId;

    @BeforeEach
    void postATransfer() {
        payer = open("100.00");
        payee = open("0.00");
        transferId = UUID.randomUUID();
        ledger.postTransfer(transfer(transferId, payer, payee, "40.00"));
    }

    @Test
    void reversal_restoresBothBalancesWithANewPostingAndKeepsTheOriginal() {
        UUID reversalId = UUID.randomUUID();

        ReverseTransferResponse response = ledger.reverseTransfer(reversal(reversalId, transferId));

        assertThat(response.getReversalPostingId()).isEqualTo(reversalId.toString());
        assertThat(response.getOriginalPostingId()).isEqualTo(transferId.toString());
        assertThat(response.getAlreadyPosted()).isFalse();
        assertThat(balanceOf(payer)).isEqualByComparingTo("100.00");
        assertThat(balanceOf(payee)).isEqualByComparingTo("0.00");
        assertThat(header(reversalId)).containsEntry("posting_type", "REVERSAL")
                .containsEntry("reverses_posting_id", transferId);
        assertThat(entryTypes(transferId)).containsOnly("TRANSFER").hasSize(2);
        assertThat(entryTypes(reversalId)).containsOnly("REVERSAL").hasSize(2);
    }

    @Test
    void retriedReversal_returnsTheOriginalResult() {
        UUID reversalId = UUID.randomUUID();
        ReverseTransferResponse first = ledger.reverseTransfer(reversal(reversalId, transferId));

        ReverseTransferResponse retry = ledger.reverseTransfer(reversal(reversalId, transferId));

        assertThat(retry.getAlreadyPosted()).isTrue();
        assertThat(retry.getPostedAt()).isEqualTo(first.getPostedAt());
        assertThat(balanceOf(payer)).isEqualByComparingTo("100.00");
    }

    /** Different reversal ids at the same moment: exactly one reverses, the database refuses the rest. */
    @Test
    void concurrentReversalsWithDifferentIds_reverseExactlyOnce() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> calls = new ArrayList<>();

        try (ExecutorService clients = Executors.newFixedThreadPool(PARALLEL_REVERSALS)) {
            for (int i = 0; i < PARALLEL_REVERSALS; i++) {
                calls.add(clients.submit(() -> {
                    start.await();
                    return outcomeOf(reversal(UUID.randomUUID(), transferId));
                }));
            }
            start.countDown();
            List<String> outcomes = new ArrayList<>();
            for (Future<String> call : calls) {
                outcomes.add(call.get());
            }
            assertThat(outcomes).containsOnlyOnce("REVERSED")
                    .filteredOn(outcome -> !"REVERSED".equals(outcome))
                    .containsOnly("POSTING_ALREADY_REVERSED");
        }
        assertThat(balanceOf(payer)).isEqualByComparingTo("100.00");
        assertThat(balanceOf(payee)).isEqualByComparingTo("0.00");
    }

    @Test
    void documentedRejections_carryTheirStatusAndErrorCode() {
        assertRejected(() -> ledger.reverseTransfer(reversal(UUID.randomUUID(), UUID.randomUUID())),
                Status.Code.NOT_FOUND, "POSTING_NOT_FOUND");
        assertRejected(() -> ledger.reverseTransfer(reversal(UUID.randomUUID(), openingDepositOf(payer))),
                Status.Code.FAILED_PRECONDITION, "POSTING_NOT_REVERSIBLE");
        assertRejected(() -> ledger.reverseTransfer(reversal(transferId, transferId)),
                Status.Code.FAILED_PRECONDITION, "INVALID_POSTING");
        assertRejected(() -> ledger.reverseTransfer(ReverseTransferRequest.newBuilder()
                .setReversalPostingId("not-a-uuid").setOriginalPostingId(transferId.toString()).build()),
                Status.Code.INVALID_ARGUMENT, "INVALID_REQUEST");
        ledger.reverseTransfer(reversal(UUID.randomUUID(), transferId));
        assertRejected(() -> ledger.reverseTransfer(reversal(UUID.randomUUID(), transferId)),
                Status.Code.ALREADY_EXISTS, "POSTING_ALREADY_REVERSED");
    }

    /** The payee spent the money: the reversal is a definite rejection and leaves no trace, not even its id. */
    @Test
    void reversalThatWouldOverdrawThePayee_isRejectedAndLeavesNoTrace() {
        Account elsewhere = open("0.00");
        ledger.postTransfer(transfer(UUID.randomUUID(), payee, elsewhere, "30.00"));
        UUID reversalId = UUID.randomUUID();

        assertRejected(() -> ledger.reverseTransfer(reversal(reversalId, transferId)),
                Status.Code.FAILED_PRECONDITION, "INSUFFICIENT_FUNDS");

        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM posting WHERE id = :id OR reverses_posting_id = :original")
                .param("id", reversalId).param("original", transferId).query(Long.class).single()).isZero();
        assertThat(balanceOf(payee)).isEqualByComparingTo("10.00");
    }

    private String outcomeOf(ReverseTransferRequest request) {
        try {
            ledger.reverseTransfer(request);
            return "REVERSED";
        } catch (StatusRuntimeException rejection) {
            return errorInfo(rejection).getReason();
        }
    }

    private Account open(String deposit) {
        return openAccountService.open(new OpenAccountCommand(CustomerId.newId(),
                new HolderName(SyntheticData.fullName()), new Tckn(SyntheticData.tckn()), TestAccounts.TRY,
                TestAccounts.money(deposit)));
    }

    private UUID openingDepositOf(Account account) {
        return jdbcClient.sql("SELECT posting_id FROM ledger_entry WHERE account_id = :id "
                        + "AND posting_type = 'OPENING_DEPOSIT'")
                .param("id", account.id().value()).query(UUID.class).single();
    }

    private static PostTransferRequest transfer(UUID postingId, Account debit, Account credit, String amount) {
        return PostTransferRequest.newBuilder()
                .setPostingId(postingId.toString())
                .setDebitAccountId(debit.id().toString())
                .setCreditAccountId(credit.id().toString())
                .setAmount(MonetaryAmount.newBuilder().setAmount(amount).setCurrency("TRY"))
                .build();
    }

    private static ReverseTransferRequest reversal(UUID reversalId, UUID originalId) {
        return ReverseTransferRequest.newBuilder()
                .setReversalPostingId(reversalId.toString())
                .setOriginalPostingId(originalId.toString())
                .build();
    }

    private BigDecimal balanceOf(Account account) {
        return jdbcClient.sql("SELECT balance FROM account WHERE id = :id").param("id", account.id().value())
                .query(BigDecimal.class).single();
    }

    private Map<String, Object> header(UUID postingId) {
        return jdbcClient.sql("SELECT posting_type, reverses_posting_id FROM posting WHERE id = :id")
                .param("id", postingId).query().singleRow();
    }

    private List<String> entryTypes(UUID postingId) {
        return jdbcClient.sql("SELECT posting_type FROM ledger_entry WHERE posting_id = :id")
                .param("id", postingId).query(String.class).list();
    }

    private static void assertRejected(ThrowingCallable call, Status.Code code, String errorCode) {
        assertThatThrownBy(call).isInstanceOfSatisfying(StatusRuntimeException.class, rejection -> {
            assertThat(rejection.getStatus().getCode()).isEqualTo(code);
            assertThat(errorInfo(rejection).getReason()).isEqualTo(errorCode);
        });
    }

    private static ErrorInfo errorInfo(StatusRuntimeException rejection) {
        try {
            return StatusProto.fromThrowable(rejection).getDetails(0).unpack(ErrorInfo.class);
        } catch (InvalidProtocolBufferException malformed) {
            throw new AssertionError("ErrorInfo detail missing", malformed);
        }
    }
}
