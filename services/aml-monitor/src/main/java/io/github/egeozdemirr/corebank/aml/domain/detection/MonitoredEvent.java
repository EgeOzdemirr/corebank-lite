package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * An event the monitor accepted: of a monitored type, with the schema version its topic names, an id, the time it
 * happened and what it did to accounts (an opening, or a transfer seen from both of its accounts). Detection works in
 * that time, not in the time the event reached Kafka, because events of different topics arrive out of order
 * (ADR-0028).
 */
public record MonitoredEvent(EventId eventId, String eventType, Instant occurredAt, List<AccountActivity> activities) {

    public MonitoredEvent {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(occurredAt, "occurredAt");
        activities = List.copyOf(Objects.requireNonNull(activities, "activities"));
    }
}
