package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.application.port.RecoveryAttempts;
import io.github.egeozdemirr.corebank.transfer.application.port.RecoveryCandidates;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code transfer_posting_recovery} next to the transfer rows; transfers on the review queue are never candidates. */
@Repository
class JdbcPostingRecoveryStore implements RecoveryCandidates, RecoveryAttempts {

    private static final String FIND_DUE = """
            SELECT transfer.id, transfer.correlation_id, COALESCE(recovery.attempts, 0) AS attempts
            FROM transfer
            LEFT JOIN transfer_posting_recovery recovery ON recovery.transfer_id = transfer.id
            WHERE transfer.status = 'APPROVED'
              AND transfer.approved_at <= :approvedBefore
              AND (recovery.next_attempt_at IS NULL OR recovery.next_attempt_at <= :now)
              AND NOT EXISTS (SELECT 1 FROM transfer_review review WHERE review.transfer_id = transfer.id)
            ORDER BY transfer.approved_at, transfer.id
            LIMIT :limit
            """;

    private static final String RECORD = """
            INSERT INTO transfer_posting_recovery (transfer_id, attempts, last_attempt_at, next_attempt_at)
            VALUES (:transferId, :attempts, :attemptedAt, :nextAttemptAt)
            ON CONFLICT (transfer_id) DO UPDATE SET attempts = EXCLUDED.attempts,
                                                    last_attempt_at = EXCLUDED.last_attempt_at,
                                                    next_attempt_at = EXCLUDED.next_attempt_at
            """;

    private final JdbcClient jdbcClient;

    JdbcPostingRecoveryStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<RecoveryCandidate> findDue(Instant approvedBefore, Instant now, int limit) {
        return jdbcClient.sql(FIND_DUE)
                .param("approvedBefore", Timestamp.from(approvedBefore))
                .param("now", Timestamp.from(now))
                .param("limit", limit)
                .query((row, rowNumber) -> new RecoveryCandidate(
                        new TransferId(row.getObject("id", UUID.class)),
                        correlationIdOrNew(row.getString("correlation_id")),
                        row.getInt("attempts")))
                .list();
    }

    @Override
    public void recordUnknownOutcome(TransferId transferId, int attempts, Instant attemptedAt, Instant nextAttemptAt) {
        jdbcClient.sql(RECORD)
                .param("transferId", transferId.value())
                .param("attempts", attempts)
                .param("attemptedAt", Timestamp.from(attemptedAt))
                .param("nextAttemptAt", Timestamp.from(nextAttemptAt))
                .update();
    }

    /** Transfers created before the correlation id was stored (migration V4) get a fresh one. */
    private static String correlationIdOrNew(String stored) {
        return Optional.ofNullable(stored).orElseGet(() -> UUID.randomUUID().toString());
    }
}
