package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.domain.alert.InvalidAlertException;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.InvalidSanctionsListException;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

/**
 * Reads the fields of an alert event. A missing, mistyped or refused value is an {@link InvalidAlertException} that
 * names the field, never its value.
 */
final class AlertFields {

    private static final String AMOUNT = "amount";
    private static final String CURRENCY = "currency";

    private AlertFields() {
    }

    static JsonNode object(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isObject()) {
            throw new InvalidAlertException(field + " is missing or not an object");
        }
        return value;
    }

    static String text(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isString() || value.stringValue().isBlank()) {
            throw new InvalidAlertException(field + " is missing or not a text");
        }
        return value.stringValue();
    }

    static int integer(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new InvalidAlertException(field + " is missing or not an integer");
        }
        return value.intValue();
    }

    static UUID uuid(JsonNode parent, String field) {
        return value(parent, field, UUID::fromString);
    }

    static Instant instant(JsonNode parent, String field) {
        return value(parent, field, Instant::parse);
    }

    static Money money(JsonNode parent, String field) {
        JsonNode amount = object(parent, field);
        return new Money(value(amount, AMOUNT, BigDecimal::new), value(amount, CURRENCY, Currency::getInstance));
    }

    static <T> List<T> identifiers(JsonNode parent, String field, Function<UUID, T> type) {
        JsonNode values = parent.get(field);
        if (values == null || !values.isArray()) {
            throw new InvalidAlertException(field + " is missing or not a list");
        }
        List<T> identifiers = new ArrayList<>();
        for (JsonNode value : values) {
            if (!value.isString()) {
                throw new InvalidAlertException(field + " holds something other than identifiers");
            }
            identifiers.add(type.apply(parse(field, value.stringValue(), UUID::fromString)));
        }
        return identifiers;
    }

    static <T> T value(JsonNode parent, String field, Function<String, T> parser) {
        return parse(field, text(parent, field), parser);
    }

    /** A value the domain or the JDK refuses makes the event invalid; the message names the field only. */
    private static <T> T parse(String field, String text, Function<String, T> parser) {
        try {
            return parser.apply(text);
        } catch (IllegalArgumentException | DateTimeException | InvalidSanctionsListException malformed) {
            throw new InvalidAlertException(field + " is malformed", malformed);
        }
    }
}
