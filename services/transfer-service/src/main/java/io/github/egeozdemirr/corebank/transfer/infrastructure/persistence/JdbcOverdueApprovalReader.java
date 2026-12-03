package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.application.port.OverdueApprovalReader;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Uses the stored business day of the request and the index on {@code (status, business_day)}. */
@Repository
class JdbcOverdueApprovalReader implements OverdueApprovalReader {

    private static final String FIND = """
            SELECT id, correlation_id
            FROM transfer
            WHERE status = 'PENDING_APPROVAL' AND business_day < :today
            ORDER BY requested_at, id
            LIMIT :limit
            """;

    private final JdbcClient jdbcClient;

    JdbcOverdueApprovalReader(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<OverdueApproval> findRequestedBefore(LocalDate today, int limit) {
        return jdbcClient.sql(FIND)
                .param("today", Date.valueOf(today))
                .param("limit", limit)
                .query((row, rowNumber) -> new OverdueApproval(
                        new TransferId(row.getObject("id", UUID.class)),
                        correlationIdOrNew(row.getString("correlation_id"))))
                .list();
    }

    /** Transfers created before the correlation id was stored (migration V4) get a fresh one. */
    private static String correlationIdOrNew(String stored) {
        return Optional.ofNullable(stored).orElseGet(() -> UUID.randomUUID().toString());
    }
}
