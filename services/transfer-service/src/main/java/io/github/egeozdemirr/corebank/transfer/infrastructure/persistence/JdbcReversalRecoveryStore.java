package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.application.port.ReversalRecoveryAttempts;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalRecoveryCandidates;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code reversal_posting_recovery} next to the reversal rows; reversals on the review queue are never candidates. */
@Repository
class JdbcReversalRecoveryStore implements ReversalRecoveryCandidates, ReversalRecoveryAttempts {

    private static final String FIND_DUE = """
            SELECT reversal.id, reversal.correlation_id, COALESCE(recovery.attempts, 0) AS attempts
            FROM transfer_reversal reversal
            LEFT JOIN reversal_posting_recovery recovery ON recovery.reversal_id = reversal.id
            WHERE reversal.status = 'APPROVED'
              AND reversal.approved_at <= :approvedBefore
              AND (recovery.next_attempt_at IS NULL OR recovery.next_attempt_at <= :now)
              AND NOT EXISTS (SELECT 1 FROM reversal_review review WHERE review.reversal_id = reversal.id)
            ORDER BY reversal.approved_at, reversal.id
            LIMIT :limit
            """;

    private static final String RECORD = """
            INSERT INTO reversal_posting_recovery (reversal_id, attempts, last_attempt_at, next_attempt_at)
            VALUES (:reversalId, :attempts, :attemptedAt, :nextAttemptAt)
            ON CONFLICT (reversal_id) DO UPDATE SET attempts = EXCLUDED.attempts,
                                                    last_attempt_at = EXCLUDED.last_attempt_at,
                                                    next_attempt_at = EXCLUDED.next_attempt_at
            """;

    private final JdbcClient jdbcClient;

    JdbcReversalRecoveryStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<ReversalRecoveryCandidate> findDue(Instant approvedBefore, Instant now, int limit) {
        return jdbcClient.sql(FIND_DUE)
                .param("approvedBefore", Timestamp.from(approvedBefore))
                .param("now", Timestamp.from(now))
                .param("limit", limit)
                .query((row, rowNumber) -> new ReversalRecoveryCandidate(
                        new ReversalId(row.getObject("id", UUID.class)), row.getString("correlation_id"),
                        row.getInt("attempts")))
                .list();
    }

    @Override
    public void recordUnknownOutcome(ReversalId reversalId, int attempts, Instant attemptedAt,
                                     Instant nextAttemptAt) {
        jdbcClient.sql(RECORD)
                .param("reversalId", reversalId.value())
                .param("attempts", attempts)
                .param("attemptedAt", Timestamp.from(attemptedAt))
                .param("nextAttemptAt", Timestamp.from(nextAttemptAt))
                .update();
    }
}
