package io.github.egeozdemirr.corebank.audit.domain.trail;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * One published event as the audit trail keeps it: the envelope fields for searching, and the whole message as it
 * was published.
 *
 * <p>The payload is the exact message text, not parsed JSON: the hash is computed over these characters, and a
 * re-serialisation (key order, number format) would change them. {@code occurredAt} is cut to microseconds, the
 * precision PostgreSQL stores, so the hash of a stored record can be computed again from what was read back.
 *
 * <p>Only missing values are refused here. Whether a text field may be blank is decided where messages are read, so
 * that a stored record changed behind the service's back can still be loaded and reported as broken.
 */
public record AuditedEvent(UUID eventId, String eventType, int schemaVersion, String topic, Instant occurredAt,
                           String correlationId, String actorUserId, String payload) {

    public AuditedEvent {
        require(eventId, "eventId");
        require(eventType, "eventType");
        require(topic, "topic");
        require(occurredAt, "occurredAt");
        require(correlationId, "correlationId");
        require(actorUserId, "actorUserId");
        require(payload, "payload");
        if (schemaVersion <= 0) {
            throw new InvalidAuditEventException(InvalidAuditEventException.Violation.INVALID_FIELD, "schemaVersion");
        }
        occurredAt = occurredAt.truncatedTo(ChronoUnit.MICROS);
    }

    private static void require(Object value, String field) {
        if (value == null) {
            throw new InvalidAuditEventException(InvalidAuditEventException.Violation.MISSING_FIELD, field);
        }
    }
}
