package io.github.egeozdemirr.corebank.e2e.support;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Reads audit records as {@link Databases} returns them. The chain keeps events in the order they arrived, and events
 * of different topics arrive in no fixed order (ADR-0010): the business order is the order they occurred in, so tests
 * compare {@code occurred_at}, never the chain's order, across topics.
 */
public final class AuditRecords {

    private AuditRecords() {
    }

    /** When the one record of the given event type occurred. */
    public static Instant occurredAt(List<Map<String, Object>> records, String eventType) {
        List<Object> times = records.stream()
                .filter(record -> eventType.equals(record.get("event_type")))
                .map(record -> record.get("occurred_at"))
                .toList();
        if (times.size() != 1) {
            throw new AssertionError("Expected one " + eventType + " record, found " + times.size());
        }
        return switch (times.getFirst()) {
            case Timestamp timestamp -> timestamp.toInstant();
            case OffsetDateTime dateTime -> dateTime.toInstant();
            default -> throw new IllegalStateException("Unexpected occurred_at type: " + times.getFirst().getClass());
        };
    }
}
