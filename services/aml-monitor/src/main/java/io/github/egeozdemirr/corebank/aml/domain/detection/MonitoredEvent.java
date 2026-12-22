package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ScreenedParty;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * An event the monitor accepted: of a monitored type, with the schema version its topic names, an id, the time it
 * happened and what it did to accounts (an opening, or a transfer seen from both of its accounts). Detection works in
 * that time, not in the time the event reached Kafka, because events of different topics arrive out of order
 * (ADR-0028). The names it gives account holders are screened against the sanctions lists (R05, ADR-0031) while the
 * event passes; an event is never stored or serialised, so they reach no state store, internal topic or log.
 */
public record MonitoredEvent(EventId eventId, String eventType, Instant occurredAt, List<AccountActivity> activities,
                             List<ScreenedParty> parties) {

    public MonitoredEvent {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(occurredAt, "occurredAt");
        activities = List.copyOf(Objects.requireNonNull(activities, "activities"));
        parties = List.copyOf(Objects.requireNonNull(parties, "parties"));
    }

    /** An event that names nobody to screen. */
    public MonitoredEvent(EventId eventId, String eventType, Instant occurredAt, List<AccountActivity> activities) {
        this(eventId, eventType, occurredAt, activities, List.of());
    }
}
