package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.identifiers;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.instant;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.integer;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.money;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.object;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.text;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.uuid;
import static io.github.egeozdemirr.corebank.aml.infrastructure.alertstore.AlertFields.value;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.InvalidAlertException;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.ParameterDigest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.math.BigDecimal;
import java.time.Instant;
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
            Alert alert = alert(payload, detectedAt);
            return new RaisedAlert(eventId, alert, SanctionsMatchReader.read(payload, alert));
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
}
