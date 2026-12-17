package io.github.egeozdemirr.corebank.aml.domain.event;

import java.time.Instant;
import java.util.Objects;

/**
 * An event the monitor accepted: of a monitored type, with the schema version its topic names, an id and the time it
 * happened. Detection works in that time, not in the time the event reached Kafka, because events of different topics
 * arrive out of order (ADR-0028).
 */
public record MonitoredEvent(EventId eventId, String eventType, Instant occurredAt) {

    public MonitoredEvent {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
