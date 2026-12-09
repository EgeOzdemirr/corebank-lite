package io.github.egeozdemirr.corebank.outbox;

import java.sql.Timestamp;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Writes an event into the outbox, in the transaction of the business change it reports (ADR-0007): both are
 * committed together or not at all. The database numbers the row ({@code sequence_number}), which fixes the publishing
 * order; the work's traceparent is kept with it (ADR-0019).
 */
public class OutboxWriter {

    private static final String INSERT = """
            INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, schema_version, topic,
                                      partition_key, payload_ciphertext, occurred_at, trace_parent)
            VALUES (:id, :aggregateType, :aggregateId, :eventType, :schemaVersion, :topic, :partitionKey, :payload,
                    :occurredAt, :traceParent)
            """;

    private final JdbcClient jdbcClient;
    private final OutboxPayloadCodec codec;
    private final CurrentTraceParent traceParent;

    OutboxWriter(JdbcClient jdbcClient, OutboxPayloadCodec codec, CurrentTraceParent traceParent) {
        this.jdbcClient = jdbcClient;
        this.codec = codec;
        this.traceParent = traceParent;
    }

    /** Fails outside a transaction: a row written apart from the business change would break the outbox guarantee. */
    public void append(OutboxMessage event) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("An outbox event must be written in the business transaction: "
                    + event.eventId());
        }
        jdbcClient.sql(INSERT)
                .param("id", event.eventId())
                .param("aggregateType", event.aggregateType())
                .param("aggregateId", event.aggregateId())
                .param("eventType", event.eventType())
                .param("schemaVersion", event.schemaVersion())
                .param("topic", event.topic())
                .param("partitionKey", event.partitionKey())
                .param("payload", codec.encode(event.message(), event.eventId()))
                .param("occurredAt", Timestamp.from(event.occurredAt()))
                .param("traceParent", traceParent.value().orElse(null))
                .update();
    }
}
