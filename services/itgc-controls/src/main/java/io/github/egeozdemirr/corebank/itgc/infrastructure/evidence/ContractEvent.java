package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An event of the expected type and schema version (ADR-0001), read field by field. Only what a control tests is ever
 * read from it: names, IBANs and amounts stay in the message.
 */
final class ContractEvent {

    private static final String MESSAGE = "message";
    private static final String EVENT_TYPE = "eventType";
    private static final String SCHEMA_VERSION = "schemaVersion";
    private static final String PAYLOAD = "payload";

    private final JsonNode envelope;

    private ContractEvent(JsonNode envelope) {
        this.envelope = envelope;
    }

    static ContractEvent read(JsonMapper mapper, @Nullable String message, EventCatalog definition) {
        ContractEvent event = new ContractEvent(parse(mapper, message));
        if (!definition.eventType().equals(event.envelope.path(EVENT_TYPE).asString(""))) {
            throw new InvalidEventException(EVENT_TYPE);
        }
        if (event.envelope.path(SCHEMA_VERSION).asInt(0) != definition.schemaVersion()) {
            throw new InvalidEventException(SCHEMA_VERSION);
        }
        return event;
    }

    private static JsonNode parse(JsonMapper mapper, @Nullable String message) {
        if (message == null) {
            throw new InvalidEventException(MESSAGE);
        }
        try {
            return mapper.readTree(message);
        } catch (JacksonException malformed) {
            throw new InvalidEventException(MESSAGE, malformed);
        }
    }

    UUID eventId() {
        return convert("eventId", envelope.path("eventId"), UUID::fromString);
    }

    Instant occurredAt() {
        return convert("occurredAt", envelope.path("occurredAt"), Instant::parse);
    }

    String actor() {
        return convert("actorUserId", envelope.path("actorUserId"), Function.identity());
    }

    /** A field every event of the type has. */
    String text(String field) {
        return value(field, Function.identity());
    }

    <T> T value(String field, Function<String, T> conversion) {
        return convert(field, at(field), conversion);
    }

    /** Empty if the event says null; a field that is not there at all is no such answer. */
    Optional<String> optionalText(String field) {
        return optionalValue(field, Function.identity());
    }

    <T> Optional<T> optionalValue(String field, Function<String, T> conversion) {
        JsonNode node = at(field);
        return node.isNull() ? Optional.empty() : Optional.of(convert(field, node, conversion));
    }

    /** For a field a later version of the same schema added. */
    boolean has(String field) {
        return envelope.path(PAYLOAD).has(field);
    }

    boolean flag(String field) {
        JsonNode node = at(field);
        if (!node.isBoolean()) {
            throw new InvalidEventException(field);
        }
        return node.asBoolean();
    }

    /** Empty if an optional field is null or missing, as in events from before the field. */
    Optional<Boolean> flagIfSaid(String field) {
        return isSaid(field) ? Optional.of(flag(field)) : Optional.empty();
    }

    Optional<Integer> numberIfSaid(String field) {
        return isSaid(field) ? Optional.of(positiveNumber(field)) : Optional.empty();
    }

    private boolean isSaid(String field) {
        return has(field) && !at(field).isNull();
    }

    int positiveNumber(String field) {
        int number = at(field).asInt(0);
        if (number <= 0) {
            throw new InvalidEventException(field);
        }
        return number;
    }

    private JsonNode at(String field) {
        return envelope.path(PAYLOAD).path(field);
    }

    private static <T> T convert(String field, JsonNode node, Function<String, T> conversion) {
        if (!node.isString() || node.asString().isBlank()) {
            throw new InvalidEventException(field);
        }
        try {
            return conversion.apply(node.asString());
        } catch (IllegalArgumentException | DateTimeException invalid) {
            throw new InvalidEventException(field, invalid);
        }
    }
}
