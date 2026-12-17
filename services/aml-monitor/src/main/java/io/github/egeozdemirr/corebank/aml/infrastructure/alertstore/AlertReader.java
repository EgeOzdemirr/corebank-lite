package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.InvalidAlertException;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.ParameterDigest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads an {@code AmlAlertRaised} event (ADR-0001, ADR-0028) into an {@link Alert}, after checking its event type and
 * schema version. A malformed event becomes an {@link InvalidAlertException} that names the field, never its value.
 */
@Component
class AlertReader {

    private static final EventCatalog DEFINITION = EventCatalog.AML_ALERT_RAISED_V1;
    private static final String PAYLOAD = "payload";
    private static final String AMOUNT = "amount";
    private static final String CURRENCY = "currency";

    private final JsonMapper jsonMapper;

    AlertReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    RaisedAlert read(String message) {
        JsonNode event = parse(message);
        if (!DEFINITION.eventType().equals(text(event, "eventType"))) {
            throw new InvalidAlertException("the event type is not " + DEFINITION.eventType());
        }
        if (integer(event, "schemaVersion") != DEFINITION.schemaVersion()) {
            throw new InvalidAlertException("the schema version is not " + DEFINITION.schemaVersion());
        }
        JsonNode payload = object(event, PAYLOAD);
        EventId eventId = new EventId(uuid(event, "eventId"));
        Instant detectedAt = instant(event, "occurredAt");
        try {
            return new RaisedAlert(eventId, alert(payload, detectedAt));
        } catch (IllegalArgumentException outOfRange) {
            throw new InvalidAlertException("a value of the alert is out of range", outOfRange);
        }
    }

    private Alert alert(JsonNode payload, Instant detectedAt) {
        return new Alert(new AlertId(uuid(payload, "alertId")),
                new RuleReference(value(payload, "ruleId", RuleId::new),
                        new RuleVersion(integer(payload, "ruleVersion"))),
                value(payload, "parameterDigest", ParameterDigest::new),
                new AccountId(uuid(payload, "accountId")),
                identifiers(payload, "triggeringEventIds", EventId::new),
                identifiers(payload, "transferIds", TransferId::new),
                new DetectionWindow(instant(payload, "windowFrom"), instant(payload, "windowUntil")),
                integer(payload, "transferCount"), money(payload, "totalAmount"), money(payload, "thresholdAmount"),
                value(payload, "score", score -> new RuleWeight(new BigDecimal(score))), detectedAt);
    }

    private JsonNode parse(String message) {
        if (message == null || message.isBlank()) {
            throw new InvalidAlertException("the message is empty");
        }
        try {
            JsonNode event = jsonMapper.readTree(message);
            if (!event.isObject()) {
                throw new InvalidAlertException("the message is not a JSON object");
            }
            return event;
        } catch (JacksonException malformed) {
            throw new InvalidAlertException("the message is not JSON", malformed);
        }
    }

    private static JsonNode object(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isObject()) {
            throw new InvalidAlertException(field + " is missing or not an object");
        }
        return value;
    }

    private static String text(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isString() || value.stringValue().isBlank()) {
            throw new InvalidAlertException(field + " is missing or not a text");
        }
        return value.stringValue();
    }

    private static int integer(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new InvalidAlertException(field + " is missing or not an integer");
        }
        return value.intValue();
    }

    private static UUID uuid(JsonNode parent, String field) {
        return value(parent, field, UUID::fromString);
    }

    private static Instant instant(JsonNode parent, String field) {
        return value(parent, field, Instant::parse);
    }

    private static Money money(JsonNode parent, String field) {
        JsonNode amount = object(parent, field);
        return new Money(value(amount, AMOUNT, BigDecimal::new), value(amount, CURRENCY, Currency::getInstance));
    }

    private static <T> List<T> identifiers(JsonNode parent, String field, Function<UUID, T> type) {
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

    private static <T> T value(JsonNode parent, String field, Function<String, T> parser) {
        return parse(field, text(parent, field), parser);
    }

    /** A value the domain or the JDK refuses makes the event invalid; the message names the field only. */
    private static <T> T parse(String field, String text, Function<String, T> parser) {
        try {
            return parser.apply(text);
        } catch (IllegalArgumentException | DateTimeException malformed) {
            throw new InvalidAlertException(field + " is malformed", malformed);
        }
    }
}
