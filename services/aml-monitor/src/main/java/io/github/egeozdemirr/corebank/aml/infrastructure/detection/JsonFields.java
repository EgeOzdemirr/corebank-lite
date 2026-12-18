package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.infrastructure.detection.InvalidEventException.Violation;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

/** Reads fields of a monitored event; a missing or malformed one is refused with its name, never its value. */
final class JsonFields {

    private JsonFields() {
    }

    static JsonNode present(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            throw new InvalidEventException(Violation.MISSING_FIELD, field);
        }
        return value;
    }

    static JsonNode object(JsonNode node, String field) {
        JsonNode value = present(node, field);
        if (!value.isObject()) {
            throw new InvalidEventException(Violation.INVALID_FIELD, field);
        }
        return value;
    }

    static String text(JsonNode node, String field) {
        JsonNode value = present(node, field);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw new InvalidEventException(Violation.INVALID_FIELD, field);
        }
        return value.stringValue();
    }

    static UUID uuid(JsonNode node, String field) {
        return parsed(node, field, UUID::fromString);
    }

    static Instant instant(JsonNode node, String field) {
        return parsed(node, field, Instant::parse);
    }

    /** A text the JDK or the domain refuses makes the event invalid. */
    static <T> T parsed(JsonNode node, String field, Function<String, T> parser) {
        String text = text(node, field);
        try {
            return parser.apply(text);
        } catch (IllegalArgumentException | DateTimeException malformed) {
            throw new InvalidEventException(Violation.INVALID_FIELD, field, malformed);
        }
    }
}
