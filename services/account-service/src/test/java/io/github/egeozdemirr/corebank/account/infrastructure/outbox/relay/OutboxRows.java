package io.github.egeozdemirr.corebank.account.infrastructure.outbox.relay;

import io.github.egeozdemirr.corebank.account.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Writes outbox rows directly, so a test can choose partition keys and interleavings that the business code would
 * take long to produce. The relay forwards payloads unchanged, so a marker payload is enough here; it is encrypted as
 * the outbox adapter would (ADR-0014).
 */
final class OutboxRows {

    static final String TOPIC = EventCatalog.ACCOUNT_OPENED_V1.topic();

    /** When every row's event happened. */
    static final Instant OCCURRED_AT = Instant.parse("2026-12-04T09:00:00Z");

    private static final String INSERT = """
            INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, schema_version, topic,
                                      partition_key, payload_ciphertext, occurred_at, published_at,
                                      trace_parent)
            VALUES (:id, 'Account', :aggregateId, :eventType, 1, :topic, :partitionKey, :payload, :occurredAt,
                    :publishedAt, :traceParent)
            """;

    private final JdbcClient jdbcClient;
    private final FieldCipher cipher;

    OutboxRows(JdbcClient jdbcClient, FieldCipher cipher) {
        this.jdbcClient = jdbcClient;
        this.cipher = cipher;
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
        insert(id, partitionKey, encrypted(id), null, traceParent);
        return id;
    }

    /** An unpublished row whose ciphertext belongs to another row, as if it had been copied there. */
    UUID addUnpublishedWithCiphertextOf(UUID otherRow, String partitionKey) {
        UUID id = UUID.randomUUID();
        byte[] copied = cipher.encrypt(marker(id), ProtectedColumn.OUTBOX_EVENT_PAYLOAD, otherRow);
        insert(id, partitionKey, copied, null, null);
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

    private UUID add(String partitionKey, Timestamp publishedAt) {
        UUID id = UUID.randomUUID();
        insert(id, partitionKey, encrypted(id), publishedAt, null);
        return id;
    }

    private void insert(UUID id, String partitionKey, byte[] payload, Timestamp publishedAt, String traceParent) {
        jdbcClient.sql(INSERT)
                .param("id", id)
                .param("aggregateId", UUID.fromString(partitionKey))
                .param("eventType", EventCatalog.ACCOUNT_OPENED_V1.eventType())
                .param("topic", TOPIC)
                .param("partitionKey", partitionKey)
                .param("payload", payload)
                .param("occurredAt", Timestamp.from(OCCURRED_AT))
                .param("publishedAt", publishedAt)
                .param("traceParent", traceParent)
                .update();
    }

    /** The marker payload, encrypted for its own row as the outbox adapter would. */
    private byte[] encrypted(UUID id) {
        return cipher.encrypt(marker(id), ProtectedColumn.OUTBOX_EVENT_PAYLOAD, id);
    }

    private static String marker(UUID id) {
        return "{\"marker\":\"" + id + "\"}";
    }
}
