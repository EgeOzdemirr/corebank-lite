package io.github.egeozdemirr.corebank.audit.infrastructure.persistence;

import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailWriter;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHash;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.domain.trail.HashFormat;
import io.github.egeozdemirr.corebank.audit.domain.trail.PlaintextPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.StoredPayload;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Insert-only access to {@code audit_record}; the table's triggers refuse every update and delete. A record's message
 * is stored in the column its hash format names: plaintext for v1 records from before ADR-0014, ciphertext for v2.
 * The adapter only moves the bytes; encryption happens before the record is hashed.
 */
@Repository
class JdbcAuditTrail implements AuditTrailWriter, AuditTrailReader {

    private static final String INSERT = """
            INSERT INTO audit_record (sequence_number, event_id, event_type, schema_version, topic, occurred_at,
                                      correlation_id, actor_user_id, hash_format, payload, payload_ciphertext,
                                      recorded_at, previous_hash, record_hash)
            VALUES (:sequenceNumber, :eventId, :eventType, :schemaVersion, :topic, :occurredAt,
                    :correlationId, :actorUserId, :hashFormat, :payload, :payloadCiphertext,
                    :recordedAt, :previousHash, :recordHash)
            """;

    private static final String READ_AFTER = """
            SELECT sequence_number, event_id, event_type, schema_version, topic, occurred_at, correlation_id,
                   actor_user_id, hash_format, payload, payload_ciphertext, recorded_at, previous_hash, record_hash
            FROM audit_record
            WHERE sequence_number > :after
            ORDER BY sequence_number
            LIMIT :limit
            """;

    private final JdbcClient jdbcClient;

    JdbcAuditTrail(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void append(AuditRecord record) {
        EventEnvelope envelope = record.envelope();
        jdbcClient.sql(INSERT)
                .param("sequenceNumber", record.sequenceNumber())
                .param("eventId", envelope.eventId())
                .param("eventType", envelope.eventType())
                .param("schemaVersion", envelope.schemaVersion())
                .param("topic", envelope.topic())
                .param("occurredAt", utc(envelope.occurredAt()))
                .param("correlationId", envelope.correlationId())
                .param("actorUserId", envelope.actorUserId())
                .param("hashFormat", record.hashFormat().tag())
                .param("payload", record.payload() instanceof PlaintextPayload plaintext ? plaintext.text() : null,
                        Types.VARCHAR)
                .param("payloadCiphertext",
                        record.payload() instanceof EncryptedPayload encrypted ? encrypted.ciphertext() : null,
                        Types.BINARY)
                .param("recordedAt", utc(record.recordedAt()))
                .param("previousHash", record.previousHash().hex())
                .param("recordHash", record.hash().hex())
                .update();
    }

    @Override
    public ChainHead readHead() {
        return jdbcClient.sql(JdbcAuditChainHead.READ).query(JdbcAuditChainHead::toHead).single();
    }

    @Override
    public List<AuditRecord> readAfter(long sequenceNumber, int limit) {
        return jdbcClient.sql(READ_AFTER)
                .param("after", sequenceNumber)
                .param("limit", limit)
                .query((row, rowNumber) -> toRecord(row))
                .list();
    }

    private static AuditRecord toRecord(ResultSet row) throws SQLException {
        EventEnvelope envelope = new EventEnvelope(
                row.getObject("event_id", UUID.class),
                row.getString("event_type"),
                row.getInt("schema_version"),
                row.getString("topic"),
                instant(row, "occurred_at"),
                row.getString("correlation_id"),
                row.getString("actor_user_id"));
        return new AuditRecord(row.getLong("sequence_number"), envelope, payload(row), instant(row, "recorded_at"),
                new ChainHash(row.getString("previous_hash")), new ChainHash(row.getString("record_hash")));
    }

    /** The message in the form its format hashes; the table's check constraint keeps the other column empty. */
    private static StoredPayload payload(ResultSet row) throws SQLException {
        return switch (HashFormat.fromTag(row.getString("hash_format"))) {
            case V1 -> new PlaintextPayload(row.getString("payload"));
            case V2 -> new EncryptedPayload(row.getBytes("payload_ciphertext"));
        };
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
