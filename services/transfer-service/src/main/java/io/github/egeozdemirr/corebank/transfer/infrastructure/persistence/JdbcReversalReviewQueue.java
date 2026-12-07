package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.application.ReviewReason;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReviewQueue;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcReversalReviewQueue implements ReversalReviewQueue {

    private static final String FLAG = """
            INSERT INTO reversal_review (reversal_id, reason, detected_at)
            VALUES (:reversalId, :reason, :detectedAt)
            ON CONFLICT (reversal_id, reason) DO NOTHING
            """;

    private final JdbcClient jdbcClient;

    JdbcReversalReviewQueue(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void flag(ReversalId reversalId, ReviewReason reason, Instant detectedAt) {
        jdbcClient.sql(FLAG)
                .param("reversalId", reversalId.value())
                .param("reason", reason.name())
                .param("detectedAt", Timestamp.from(detectedAt))
                .update();
    }
}
