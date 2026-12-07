package io.github.egeozdemirr.corebank.audit.api.messaging;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.domain.trail.InvalidAuditEventException;
import io.github.egeozdemirr.corebank.audit.domain.trail.InvalidAuditEventException.Violation;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the envelope of a published message (ADR-0001) and checks it against the topic it came from: the event type
 * and schema version must be the ones the event catalog names for that topic. The payload is not parsed: the audit
 * trail keeps the message exactly as published (encrypted, ADR-0014).
 *
 * <p>Parse errors become {@link InvalidAuditEventException}s, which keep the cause without its message: parsers quote
 * the text they failed on, and the message holds IBANs and names.
 */
@Component
class EnvelopeReader {

    static final String EVENT_ID = "eventId";
    static final String EVENT_TYPE = "eventType";
    static final String SCHEMA_VERSION = "schemaVersion";
    static final String OCCURRED_AT = "occurredAt";
    static final String CORRELATION_ID = "correlationId";
    static final String ACTOR_USER_ID = "actorUserId";
    private static final String MESSAGE = "message";
    private static final String TOPIC = "topic";

    private static final Map<String, EventCatalog> CATALOG_BY_TOPIC = Arrays.stream(EventCatalog.values())
            .collect(Collectors.toUnmodifiableMap(EventCatalog::topic, Function.identity()));

    private final JsonMapper jsonMapper;

    EnvelopeReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    AuditedEvent read(String topic, String message) {
        EventCatalog definition = definitionOf(topic);
        JsonNode envelope = parse(message);
        String eventType = text(envelope, EVENT_TYPE);
        if (!definition.eventType().equals(eventType)) {
            throw new InvalidAuditEventException(Violation.EVENT_TYPE_MISMATCH, EVENT_TYPE);
        }
        int schemaVersion = schemaVersion(envelope);
        if (definition.schemaVersion() != schemaVersion) {
            throw new InvalidAuditEventException(Violation.SCHEMA_VERSION_MISMATCH, SCHEMA_VERSION);
        }
        return new AuditedEvent(new EventEnvelope(eventId(envelope), eventType, schemaVersion, topic,
                occurredAt(envelope), text(envelope, CORRELATION_ID), text(envelope, ACTOR_USER_ID)), message);
    }

    private static EventCatalog definitionOf(String topic) {
        EventCatalog definition = CATALOG_BY_TOPIC.get(topic);
        if (definition == null) {
            throw new InvalidAuditEventException(Violation.UNKNOWN_TOPIC, TOPIC);
        }
        return definition;
    }

    private JsonNode parse(String message) {
        if (message == null || message.isBlank()) {
            throw new InvalidAuditEventException(Violation.MISSING_FIELD, MESSAGE);
        }
        try {
            JsonNode envelope = jsonMapper.readTree(message);
            if (!envelope.isObject()) {
                throw new InvalidAuditEventException(Violation.MALFORMED_JSON, MESSAGE);
            }
            return envelope;
        } catch (JacksonException exception) {
            throw new InvalidAuditEventException(Violation.MALFORMED_JSON, MESSAGE, exception);
        }
    }

    private static String text(JsonNode envelope, String field) {
        JsonNode value = present(envelope, field);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw new InvalidAuditEventException(Violation.INVALID_FIELD, field);
        }
        return value.stringValue();
    }

    private static int schemaVersion(JsonNode envelope) {
        JsonNode value = present(envelope, SCHEMA_VERSION);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new InvalidAuditEventException(Violation.INVALID_FIELD, SCHEMA_VERSION);
        }
        return value.intValue();
    }

    private static UUID eventId(JsonNode envelope) {
        try {
            return UUID.fromString(text(envelope, EVENT_ID));
        } catch (IllegalArgumentException exception) {
            throw new InvalidAuditEventException(Violation.INVALID_FIELD, EVENT_ID, exception);
        }
    }

    private static Instant occurredAt(JsonNode envelope) {
        try {
            return Instant.parse(text(envelope, OCCURRED_AT));
        } catch (DateTimeParseException exception) {
            throw new InvalidAuditEventException(Violation.INVALID_FIELD, OCCURRED_AT, exception);
        }
    }

    private static JsonNode present(JsonNode envelope, String field) {
        JsonNode value = envelope.get(field);
        if (value == null || value.isNull()) {
            throw new InvalidAuditEventException(Violation.MISSING_FIELD, field);
        }
        return value;
    }
}
