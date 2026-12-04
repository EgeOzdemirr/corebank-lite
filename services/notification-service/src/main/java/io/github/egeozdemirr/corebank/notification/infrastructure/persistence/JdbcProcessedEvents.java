package io.github.egeozdemirr.corebank.notification.infrastructure.persistence;

import io.github.egeozdemirr.corebank.notification.application.port.ProcessedEvents;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * A concurrent second delivery of the same event waits on the first one's uncommitted row and then inserts nothing,
 * so exactly one of them sends the notifications.
 */
@Repository
class JdbcProcessedEvents implements ProcessedEvents {

    private static final String MARK = """
            INSERT INTO processed_events (event_id, processed_at)
            VALUES (:eventId, :processedAt)
            ON CONFLICT (event_id) DO NOTHING
            """;

    private final JdbcClient jdbcClient;

    JdbcProcessedEvents(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public boolean markProcessed(UUID eventId, Instant processedAt) {
        return jdbcClient.sql(MARK)
                .param("eventId", eventId)
                .param("processedAt", OffsetDateTime.ofInstant(processedAt, ZoneOffset.UTC))
                .update() > 0;
    }
}
