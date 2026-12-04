package io.github.egeozdemirr.corebank.audit.infrastructure.persistence;

import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailWriter;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHash;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Insert-only access to {@code audit_record}; the table's triggers refuse every update and delete. */
@Repository
class JdbcAuditTrail implements AuditTrailWriter, AuditTrailReader {

    private static final String INSERT = """
            INSERT INTO audit_record (sequence_number, event_id, event_type, schema_version, topic, occurred_at,
                                      correlation_id, actor_user_id, payload, recorded_at, previous_hash, record_hash)
            VALUES (:sequenceNumber, :eventId, :eventType, :schemaVersion, :topic, :occurredAt,
                    :correlationId, :actorUserId, :payload, :recordedAt, :previousHash, :recordHash)
            """;

    private static final String READ_AFTER = """
            SELECT sequence_number, event_id, event_type, schema_version, topic, occurred_at, correlation_id,
                   actor_user_id, payload, recorded_at, previous_hash, record_hash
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
        AuditedEvent event = record.event();
        jdbcClient.sql(INSERT)
                .param("sequenceNumber", record.sequenceNumber())
                .param("eventId", event.eventId())
                .param("eventType", event.eventType())
                .param("schemaVersion", event.schemaVersion())
                .param("topic", event.topic())
                .param("occurredAt", utc(event.occurredAt()))
                .param("correlationId", event.correlationId())
                .param("actorUserId", event.actorUserId())
                .param("payload", event.payload())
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
        AuditedEvent event = new AuditedEvent(
                row.getObject("event_id", UUID.class),
                row.getString("event_type"),
                row.getInt("schema_version"),
                row.getString("topic"),
                instant(row, "occurred_at"),
                row.getString("correlation_id"),
                row.getString("actor_user_id"),
                row.getString("payload"));
        return new AuditRecord(row.getLong("sequence_number"), event, instant(row, "recorded_at"),
                new ChainHash(row.getString("previous_hash")), new ChainHash(row.getString("record_hash")));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
