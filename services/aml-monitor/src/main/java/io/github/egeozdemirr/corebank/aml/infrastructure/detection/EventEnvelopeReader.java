package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.JsonFields;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a monitored event (ADR-0001 contracts): its type and schema version must be the ones the event catalog names
 * for its topic, and its id and time must be readable. Of the payload, {@link ActivityReader} reads only the ids,
 * amounts and times the rules need, and {@link PartyReader} the holder's name sanctions screening needs (R05); no
 * IBAN is read, and the name stays in the event, which is never stored.
 */
final class EventEnvelopeReader {

    static final String EVENT_ID = "eventId";
    static final String EVENT_TYPE = "eventType";
    static final String SCHEMA_VERSION = "schemaVersion";
    static final String OCCURRED_AT = "occurredAt";
    private static final String MESSAGE = "message";
    private static final String TOPIC = "topic";

    private final JsonMapper jsonMapper;
    private final ActivityReader activityReader = new ActivityReader();
    private final PartyReader partyReader = new PartyReader();

    EventEnvelopeReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    MonitoredEvent read(String topic, byte[] message) {
        EventCatalog definition = MonitoredTopics.definitionOf(topic)
                .orElseThrow(() -> new InvalidEventException(Violation.UNKNOWN_TOPIC, TOPIC));
        JsonNode event = parse(message);
        if (!definition.eventType().equals(JsonFields.text(event, EVENT_TYPE))) {
            throw new InvalidEventException(Violation.EVENT_TYPE_MISMATCH, EVENT_TYPE);
        }
        if (definition.schemaVersion() != schemaVersion(event)) {
            throw new InvalidEventException(Violation.SCHEMA_VERSION_MISMATCH, SCHEMA_VERSION);
        }
        EventId eventId = new EventId(JsonFields.uuid(event, EVENT_ID));
        Instant occurredAt = occurredAt(event);
        return new MonitoredEvent(eventId, definition.eventType(), occurredAt,
                activityReader.read(definition, event, eventId, occurredAt),
                partyReader.read(definition, event, eventId, occurredAt));
    }

    /** The time the event happened, if it can be read; an event without one is refused later by {@link #read}. */
    Optional<Instant> occurredAt(byte[] message) {
        try {
            return Optional.of(occurredAt(parse(message)));
        } catch (InvalidEventException unreadable) {
            return Optional.empty();
        }
    }

    private JsonNode parse(byte[] message) {
        if (message == null || message.length == 0) {
            throw new InvalidEventException(Violation.MISSING_FIELD, MESSAGE);
        }
        try {
            JsonNode event = jsonMapper.readTree(message);
            if (!event.isObject()) {
                throw new InvalidEventException(Violation.MALFORMED_JSON, MESSAGE);
            }
            return event;
        } catch (JacksonException malformed) {
            throw new InvalidEventException(Violation.MALFORMED_JSON, MESSAGE, malformed);
        }
    }

    private static Instant occurredAt(JsonNode event) {
        return JsonFields.instant(event, OCCURRED_AT);
    }

    private static int schemaVersion(JsonNode event) {
        return JsonFields.integer(event, SCHEMA_VERSION);
    }
}
