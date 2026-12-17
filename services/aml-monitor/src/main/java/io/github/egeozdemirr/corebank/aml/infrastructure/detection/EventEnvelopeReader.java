package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.event.MonitoredEvent;
import io.github.egeozdemirr.corebank.aml.infrastructure.detection.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the envelope of a monitored event (ADR-0001 contracts): its type and schema version must be the ones the event
 * catalog names for its topic, and its id and time must be readable. The payload is left to the rules that need it, so
 * no name or IBAN is read here.
 */
final class EventEnvelopeReader {

    static final String EVENT_ID = "eventId";
    static final String EVENT_TYPE = "eventType";
    static final String SCHEMA_VERSION = "schemaVersion";
    static final String OCCURRED_AT = "occurredAt";
    private static final String MESSAGE = "message";
    private static final String TOPIC = "topic";

    private final JsonMapper jsonMapper;

    EventEnvelopeReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    MonitoredEvent read(String topic, byte[] message) {
        EventCatalog definition = MonitoredTopics.definitionOf(topic)
                .orElseThrow(() -> new InvalidEventException(Violation.UNKNOWN_TOPIC, TOPIC));
        JsonNode event = parse(message);
        if (!definition.eventType().equals(text(event, EVENT_TYPE))) {
            throw new InvalidEventException(Violation.EVENT_TYPE_MISMATCH, EVENT_TYPE);
        }
        if (definition.schemaVersion() != schemaVersion(event)) {
            throw new InvalidEventException(Violation.SCHEMA_VERSION_MISMATCH, SCHEMA_VERSION);
        }
        return new MonitoredEvent(new EventId(uuid(event, EVENT_ID)), definition.eventType(), occurredAt(event));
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
        try {
            return Instant.parse(text(event, OCCURRED_AT));
        } catch (DateTimeParseException unparsable) {
            throw new InvalidEventException(Violation.INVALID_FIELD, OCCURRED_AT, unparsable);
        }
    }

    private static int schemaVersion(JsonNode event) {
        JsonNode value = present(event, SCHEMA_VERSION);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new InvalidEventException(Violation.INVALID_FIELD, SCHEMA_VERSION);
        }
        return value.intValue();
    }

    private static UUID uuid(JsonNode node, String field) {
        try {
            return UUID.fromString(text(node, field));
        } catch (IllegalArgumentException unparsable) {
            throw new InvalidEventException(Violation.INVALID_FIELD, field, unparsable);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = present(node, field);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw new InvalidEventException(Violation.INVALID_FIELD, field);
        }
        return value.stringValue();
    }

    private static JsonNode present(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            throw new InvalidEventException(Violation.MISSING_FIELD, field);
        }
        return value;
    }
}
