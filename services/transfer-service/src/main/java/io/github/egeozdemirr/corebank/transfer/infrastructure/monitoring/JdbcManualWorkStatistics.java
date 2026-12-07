package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import io.github.egeozdemirr.corebank.transfer.application.ReviewReason;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Read at every scrape. The review queues hold only cases a person has to look at, so counting them stays cheap; the
 * reversals waiting for a checker have an index of their own (V10).
 */
@Repository
class JdbcManualWorkStatistics implements ManualWorkStatistics {

    private static final Map<ReviewQueue, String> REVIEW_QUEUE_SIZE = Map.of(
            ReviewQueue.TRANSFER, "SELECT count(*) FROM transfer_review WHERE reason = :reason",
            ReviewQueue.REVERSAL, "SELECT count(*) FROM reversal_review WHERE reason = :reason");

    private static final String OLDEST_AWAITING_APPROVAL = """
            SELECT requested_at FROM transfer_reversal
            WHERE status = 'PENDING_APPROVAL'
            ORDER BY requested_at
            LIMIT 1
            """;

    private final JdbcClient jdbcClient;

    JdbcManualWorkStatistics(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public long reviewQueueSize(ReviewQueue queue, ReviewReason reason) {
        return jdbcClient.sql(REVIEW_QUEUE_SIZE.get(queue))
                .param("reason", reason.name())
                .query(Long.class)
                .single();
    }

    @Override
    public Optional<Instant> oldestReversalAwaitingApprovalRequestedAt() {
        return jdbcClient.sql(OLDEST_AWAITING_APPROVAL)
                .query(Timestamp.class)
                .optional()
                .map(Timestamp::toInstant);
    }
}
