package io.github.egeozdemirr.corebank.transfer;

import static io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService.failReversalWithoutErrorInfo;
import static io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService.refuseReversalWith;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling.PostingRecoveryJob;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import io.grpc.Status;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/**
 * The posting recovery job's reversal round (ADR-0016): same grace, backoff and system actor as for transfers. Other
 * test classes share the database, so assertions look only at this test's reversal.
 */
class ReversalRecoveryJobIT extends ReversalApiIntegrationTest {

    private static final Instant AFTER_GRACE = TestTransfers.NOW.plusSeconds(31);

    @Autowired
    PostingRecoveryJob job;

    /** Released, not deleted: ShedLock remembers that it inserted the row and from then on only updates it. */
    @BeforeEach
    void releaseTheJobLock() {
        jdbcClient.sql("""
                INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
                VALUES ('posting-recovery', timestamp '2000-01-01 00:00:00', timestamp '2000-01-01 00:00:00',
                        'earlier-run')
                ON CONFLICT (name) DO UPDATE SET lock_until = EXCLUDED.lock_until, locked_at = EXCLUDED.locked_at,
                                                 locked_by = EXCLUDED.locked_by
                """).update();
    }

    @Test
    void unknownOutcome_isPostedLaterBySystemUnderTheRequestsCorrelationId() {
        String correlationId = "trace-" + UUID.randomUUID();
        String transferId = postedTransfer();
        String reversalId = approvedWithUnknownOutcome(transferId, correlationId);
        clock.setInstant(AFTER_GRACE);

        job.recoverDuePostings();

        assertThat(storedReversalStatus(reversalId)).isEqualTo("POSTED");
        assertThat(storedStatus(transferId)).isEqualTo("REVERSED");
        assertThat(reversalRequestsFor(reversalId)).isEqualTo(2);
        JsonNode event = reversalEventOf(reversalId, "TransferReversed");
        assertThat(event.get("actorUserId").asString()).isEqualTo("system:posting-recovery");
        assertThat(event.get("correlationId").asString()).isEqualTo(correlationId);
    }

    @Test
    void reversalWithinTheGracePeriod_isLeftToTheRequest() {
        String reversalId = approvedWithUnknownOutcome(postedTransfer(), "trace-" + UUID.randomUUID());
        clock.setInstant(TestTransfers.NOW.plusSeconds(29));

        job.recoverDuePostings();

        assertThat(storedReversalStatus(reversalId)).isEqualTo("APPROVED");
        assertThat(reversalRequestsFor(reversalId)).isOne();
    }

    @Test
    void refusalOnRecovery_rejectsTheReversal() {
        String transferId = postedTransfer();
        String reversalId = approvedWithUnknownOutcome(transferId, "trace-" + UUID.randomUUID());
        accountService.scriptReversalsFor(reversalId,
                refuseReversalWith(Status.Code.FAILED_PRECONDITION, "INSUFFICIENT_FUNDS"));
        clock.setInstant(AFTER_GRACE);

        job.recoverDuePostings();

        assertThat(storedReversalStatus(reversalId)).isEqualTo("REJECTED");
        assertThat(storedStatus(transferId)).isEqualTo("POSTED");
    }

    @Test
    void anotherUnknownOutcome_isRememberedWithItsNextAttempt() {
        String reversalId = approvedWithUnknownOutcome(postedTransfer(), "trace-" + UUID.randomUUID());
        accountService.scriptReversalsFor(reversalId, failReversalWithoutErrorInfo(Status.Code.UNAVAILABLE));
        clock.setInstant(AFTER_GRACE);

        job.recoverDuePostings();

        assertThat(storedReversalStatus(reversalId)).isEqualTo("APPROVED");
        assertThat(jdbcClient.sql("SELECT attempts FROM reversal_posting_recovery WHERE reversal_id = :id")
                .param("id", UUID.fromString(reversalId)).query(Integer.class).single()).isOne();
        job.recoverDuePostings();
        assertThat(reversalRequestsFor(reversalId)).isEqualTo(2);
    }

    @Test
    void reversalOnTheReviewQueue_isNotRetried() {
        String reversalId = approvedWithUnknownOutcome(postedTransfer(), "trace-" + UUID.randomUUID());
        jdbcClient.sql("INSERT INTO reversal_review (reversal_id, reason, detected_at) "
                        + "VALUES (:id, 'RECOVERY_EXHAUSTED', now())")
                .param("id", UUID.fromString(reversalId)).update();
        clock.setInstant(AFTER_GRACE);

        job.recoverDuePostings();

        assertThat(reversalRequestsFor(reversalId)).isOne();
    }

    private String approvedWithUnknownOutcome(String transferId, String correlationId) {
        assertThat(requestReversal(transferId, UUID.randomUUID().toString(), correlationId))
                .hasStatus(HttpStatus.CREATED);
        String reversalId = jdbcClient.sql("SELECT id FROM transfer_reversal WHERE transfer_id = :id")
                .param("id", UUID.fromString(transferId)).query(UUID.class).single().toString();
        accountService.scriptReversalsFor(reversalId, failReversalWithoutErrorInfo(Status.Code.UNAVAILABLE));
        assertThat(decideReversal(transferId, reversalId, "approval", REVERSAL_CHECKER))
                .hasStatus(HttpStatus.ACCEPTED);
        return reversalId;
    }
}
