package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.ProcessedEvents;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The alert store's processed_events table (ADR-0010). */
@Repository
class JdbcProcessedEvents implements ProcessedEvents {

    private final JdbcClient jdbc;

    JdbcProcessedEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean isProcessed(EventId eventId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM processed_events WHERE event_id = :eventId)")
                .param("eventId", eventId.value())
                .query(Boolean.class).single();
    }

    @Override
    public void markProcessed(EventId eventId, Instant processedAt) {
        jdbc.sql("""
                        INSERT INTO processed_events (event_id, processed_at) VALUES (:eventId, :processedAt)
                        ON CONFLICT (event_id) DO NOTHING""")
                .param("eventId", eventId.value())
                .param("processedAt", Timestamp.from(processedAt))
                .update();
    }
}
