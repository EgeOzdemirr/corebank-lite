package io.github.egeozdemirr.corebank.aml.infrastructure.messaging;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException.Violation;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Parses an event read by one of aml-monitor's plain consumers and checks that it is the expected event type and
 * schema version (ADR-0001). A malformed event becomes an {@link InvalidEventException} that names the field, never its
 * value.
 */
public final class CheckedEvents {

    private static final String MESSAGE = "message";
    private static final String EVENT_TYPE = "eventType";
    private static final String SCHEMA_VERSION = "schemaVersion";

    private CheckedEvents() {
    }

    /** The whole event, envelope and payload, once its type and schema version are the definition's. */
    public static JsonNode read(JsonMapper jsonMapper, String message, EventCatalog definition) {
        JsonNode event = parse(jsonMapper, message);
        if (!definition.eventType().equals(JsonFields.text(event, EVENT_TYPE))) {
            throw new InvalidEventException(Violation.EVENT_TYPE_MISMATCH, EVENT_TYPE);
        }
        if (definition.schemaVersion() != JsonFields.integer(event, SCHEMA_VERSION)) {
            throw new InvalidEventException(Violation.SCHEMA_VERSION_MISMATCH, SCHEMA_VERSION);
        }
        return event;
    }

    private static JsonNode parse(JsonMapper jsonMapper, String message) {
        if (message == null || message.isBlank()) {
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
}
