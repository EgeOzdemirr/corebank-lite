package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

/**
 * The gauges of work waiting for a person (ADR-0018) against the real queries. Other test classes share the database,
 * so the queue assertions look at changes and the age assertion at a request older than any other.
 */
class ManualWorkMetricsIT extends ReversalApiIntegrationTest {

    private static final String REVIEW_QUEUE_SIZE = "corebank.review.queue.size";
    private static final String OLDEST_AWAITING_APPROVAL = "corebank.reversals.awaiting.approval.oldest.age";
    private static final Duration LONG_FORGOTTEN = Duration.ofDays(400);

    @Autowired
    MeterRegistry meters;

    @Test
    void flaggedTransfer_countsOnTheTransferQueueUnderItsReason() {
        long before = queueSize("transfer", "POSTING_ID_CONFLICT");
        long reversalQueueBefore = queueSize("reversal", "POSTING_ID_CONFLICT");

        jdbcClient.sql("INSERT INTO transfer_review (transfer_id, reason, detected_at) "
                        + "VALUES (:id, 'POSTING_ID_CONFLICT', now())")
                .param("id", UUID.fromString(postedTransfer())).update();

        assertThat(queueSize("transfer", "POSTING_ID_CONFLICT")).isEqualTo(before + 1);
        assertThat(queueSize("reversal", "POSTING_ID_CONFLICT")).isEqualTo(reversalQueueBefore);
    }

    @Test
    void flaggedReversal_countsOnTheReversalQueueUnderItsReason() {
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);
        long before = queueSize("reversal", "POSTING_ALREADY_REVERSED");

        jdbcClient.sql("INSERT INTO reversal_review (reversal_id, reason, detected_at) "
                        + "VALUES (:id, 'POSTING_ALREADY_REVERSED', now())")
                .param("id", UUID.fromString(reversalId)).update();

        assertThat(queueSize("reversal", "POSTING_ALREADY_REVERSED")).isEqualTo(before + 1);
        // Leaves no reversal waiting for a checker behind for the other test classes.
        assertThat(decideReversal(transferId, reversalId, "rejection", REVERSAL_CHECKER)).hasStatus(HttpStatus.OK);
    }

    @Test
    void oldestReversalAwaitingApproval_isMeasuredFromItsRequestUntilACheckerDecides() {
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);
        Instant requestedLongAgo = TestTransfers.NOW.minus(LONG_FORGOTTEN);
        jdbcClient.sql("UPDATE transfer_reversal SET requested_at = :requestedAt WHERE id = :id")
                .param("requestedAt", Timestamp.from(requestedLongAgo))
                .param("id", UUID.fromString(reversalId)).update();

        assertThat(oldestAwaitingApprovalSeconds()).isEqualTo(LONG_FORGOTTEN.toSeconds());

        assertThat(decideReversal(transferId, reversalId, "rejection", REVERSAL_CHECKER)).hasStatus(HttpStatus.OK);

        assertThat(oldestAwaitingApprovalSeconds()).isLessThan(LONG_FORGOTTEN.toSeconds());
    }

    private long queueSize(String queue, String reason) {
        return (long) meters.get(REVIEW_QUEUE_SIZE).tag("queue", queue).tag("reason", reason).gauge().value();
    }

    private long oldestAwaitingApprovalSeconds() {
        return (long) meters.get(OLDEST_AWAITING_APPROVAL).gauge().value();
    }
}
