package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The relay's view of the outbox table: claim, find older rows held elsewhere, mark published, delete old rows, and
 * when the oldest unpublished event happened. A
 * claimed message is decrypted here, so it reaches Kafka as the contract defines it (ADR-0014: Kafka still carries it
 * in plaintext until the week 6 Kafka security work).
 */
@Repository
class JdbcOutboxRelayStore {

    /**
     * Rows another relay instance has locked are skipped, not waited for, so instances never block each other. The
     * locks last until the caller's transaction ends.
     */
    private static final String CLAIM = """
            SELECT id, sequence_number, topic, partition_key, event_type, schema_version, payload_ciphertext,
                   trace_parent
              FROM outbox_event
             WHERE published_at IS NULL
             ORDER BY sequence_number
             LIMIT :limit
               FOR UPDATE SKIP LOCKED
            """;

    private static final String OLDEST_UNPUBLISHED_OUTSIDE_CLAIM = """
            SELECT partition_key, MIN(sequence_number) AS oldest
              FROM outbox_event
             WHERE published_at IS NULL
               AND partition_key IN (:partitionKeys)
               AND id NOT IN (:claimedIds)
             GROUP BY partition_key
            """;

    /** Read through the partial index of unpublished rows; locked rows are read too, they are still waiting. */
    private static final String OLDEST_UNPUBLISHED_OCCURRED_AT = """
            SELECT occurred_at
              FROM outbox_event
             WHERE published_at IS NULL
             ORDER BY sequence_number
             LIMIT 1
            """;

    private static final String MARK_PUBLISHED = """
            UPDATE outbox_event SET published_at = :publishedAt WHERE id IN (:ids)
            """;

    private static final String DELETE_PUBLISHED_BEFORE = """
            DELETE FROM outbox_event
             WHERE id IN (SELECT id FROM outbox_event
                           WHERE published_at < :cutoff
                           ORDER BY published_at
                           LIMIT :limit)
            """;

    private final JdbcClient jdbcClient;
    private final FieldCipher cipher;

    JdbcOutboxRelayStore(JdbcClient jdbcClient, FieldCipher cipher) {
        this.jdbcClient = jdbcClient;
        this.cipher = cipher;
    }

    /** The oldest unpublished rows nobody else holds, in sequence order, locked until the transaction ends. */
    List<PendingOutboxEvent> claimBatch(int limit) {
        return jdbcClient.sql(CLAIM)
                .param("limit", limit)
                .query((row, rowNumber) -> pendingEvent(row))
                .list();
    }

    /**
     * Per partition key of {@code claimed}: the sequence number of the oldest unpublished row that is not part of the
     * claim. Such a row is held by another relay instance (or was committed after the claim); every claimed row of
     * that key behind it has to wait, or the key's events would reach Kafka out of order.
     */
    Map<String, Long> oldestUnpublishedOutside(List<PendingOutboxEvent> claimed) {
        if (claimed.isEmpty()) {
            return Map.of();
        }
        Set<String> partitionKeys = claimed.stream().map(PendingOutboxEvent::partitionKey).collect(Collectors.toSet());
        List<UUID> claimedIds = claimed.stream().map(PendingOutboxEvent::id).toList();
        return jdbcClient.sql(OLDEST_UNPUBLISHED_OUTSIDE_CLAIM)
                .param("partitionKeys", partitionKeys)
                .param("claimedIds", claimedIds)
                .query((resultSet, rowNumber) -> Map.entry(resultSet.getString("partition_key"),
                        resultSet.getLong("oldest")))
                .stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    void markPublished(Collection<UUID> ids, Instant publishedAt) {
        if (ids.isEmpty()) {
            return;
        }
        jdbcClient.sql(MARK_PUBLISHED)
                .param("ids", ids)
                .param("publishedAt", Timestamp.from(publishedAt))
                .update();
    }

    /** When the oldest event still waiting to be published happened; empty if none is waiting. */
    Optional<Instant> oldestUnpublishedOccurredAt() {
        return jdbcClient.sql(OLDEST_UNPUBLISHED_OCCURRED_AT)
                .query(Timestamp.class)
                .optional()
                .map(Timestamp::toInstant);
    }

    /** Deletes at most {@code limit} rows published before {@code cutoff}; returns how many it deleted. */
    int deletePublishedBefore(Instant cutoff, int limit) {
        return jdbcClient.sql(DELETE_PUBLISHED_BEFORE)
                .param("cutoff", Timestamp.from(cutoff))
                .param("limit", limit)
                .update();
    }

    private PendingOutboxEvent pendingEvent(ResultSet row) throws SQLException {
        UUID id = row.getObject("id", UUID.class);
        String message = cipher.decrypt(row.getBytes("payload_ciphertext"), ProtectedColumn.OUTBOX_EVENT_PAYLOAD, id);
        return new PendingOutboxEvent(id, row.getLong("sequence_number"), row.getString("topic"),
                row.getString("partition_key"), row.getString("event_type"), row.getInt("schema_version"), message,
                row.getString("trace_parent"));
    }
}
