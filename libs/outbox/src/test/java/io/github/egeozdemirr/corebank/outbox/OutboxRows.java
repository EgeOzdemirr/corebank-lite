package io.github.egeozdemirr.corebank.outbox;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Writes outbox rows directly, so a test can choose partition keys and interleavings that business code would take
 * long to produce. The relay forwards messages unchanged, so a marker message is enough; it is encoded for its row as
 * the writer would.
 */
final class OutboxRows {

    static final String TOPIC = ContainersConfiguration.TOPIC;
    static final String EVENT_TYPE = "Recorded";

    /** When every row's event happened. */
    static final Instant OCCURRED_AT = Instant.parse("2026-12-04T09:00:00Z");

    private static final String INSERT = """
            INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, schema_version, topic,
                                      partition_key, payload_ciphertext, occurred_at, published_at,
                                      trace_parent)
            VALUES (:id, 'Record', :aggregateId, :eventType, 1, :topic, :partitionKey, :payload, :occurredAt,
                    :publishedAt, :traceParent)
            """;

    private final JdbcClient jdbcClient;
    private final OutboxPayloadCodec codec;

    OutboxRows(JdbcClient jdbcClient, OutboxPayloadCodec codec) {
        this.jdbcClient = jdbcClient;
        this.codec = codec;
    }

    UUID addUnpublished(String partitionKey) {
        return add(partitionKey, null);
    }

    UUID addPublished(String partitionKey, Instant publishedAt) {
        return add(partitionKey, Timestamp.from(publishedAt));
    }

    /** An unpublished row written inside a trace (ADR-0019). */
    UUID addUnpublishedTraced(String partitionKey, String traceParent) {
        UUID id = UUID.randomUUID();
        insert(id, partitionKey, codec.encode(marker(id), id), null, traceParent);
        return id;
    }

    /** An unpublished row whose stored message belongs to another row, as if it had been copied there. */
    UUID addUnpublishedWithPayloadOf(UUID otherRow, String partitionKey) {
        UUID id = UUID.randomUUID();
        insert(id, partitionKey, codec.encode(marker(id), otherRow), null, null);
        return id;
    }

    void delete(UUID id) {
        jdbcClient.sql("DELETE FROM outbox_event WHERE id = :id").param("id", id).update();
    }

    long countUnpublished(Collection<UUID> ids) {
        return jdbcClient.sql("SELECT COUNT(*) FROM outbox_event WHERE published_at IS NULL AND id IN (:ids)")
                .param("ids", ids)
                .query(Long.class)
                .single();
    }

    boolean exists(UUID id) {
        return jdbcClient.sql("SELECT COUNT(*) FROM outbox_event WHERE id = :id")
                .param("id", id)
                .query(Long.class)
                .single() == 1L;
    }

    static String marker(UUID id) {
        return "{\"marker\":\"" + id + "\"}";
    }

    private UUID add(String partitionKey, Timestamp publishedAt) {
        UUID id = UUID.randomUUID();
        insert(id, partitionKey, codec.encode(marker(id), id), publishedAt, null);
        return id;
    }

    private void insert(UUID id, String partitionKey, byte[] payload, Timestamp publishedAt, String traceParent) {
        jdbcClient.sql(INSERT)
                .param("id", id)
                .param("aggregateId", UUID.fromString(partitionKey))
                .param("eventType", EVENT_TYPE)
                .param("topic", TOPIC)
                .param("partitionKey", partitionKey)
                .param("payload", payload)
                .param("occurredAt", Timestamp.from(OCCURRED_AT))
                .param("publishedAt", publishedAt)
                .param("traceParent", traceParent)
                .update();
    }
}
