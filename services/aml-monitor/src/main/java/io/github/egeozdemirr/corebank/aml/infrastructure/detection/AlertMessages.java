package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.NameBasedUuid;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertRaisedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertRaisedV1;
import io.github.egeozdemirr.corebank.contracts.events.common.MonetaryAmountV1;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an alert as an {@code AmlAlertRaised} v1 event (ADR-0001, ADR-0028). Its event id is derived from the alert
 * id, so the same alert is the same event; detection is work no user requested, so the actor is the system actor
 * {@value #ACTOR} (ADR-0008), and an alert starts its own correlation, named by the alert id.
 */
final class AlertMessages {

    static final String ACTOR = "system:aml-detection";
    private static final EventCatalog DEFINITION = EventCatalog.AML_ALERT_RAISED_V1;

    private final JsonMapper jsonMapper;

    AlertMessages(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    static EventId eventIdOf(Alert alert) {
        return new EventId(NameBasedUuid.of(DEFINITION.eventType() + "\n" + alert.alertId()));
    }

    byte[] write(Alert alert) {
        return jsonMapper.writeValueAsBytes(new AmlAlertRaisedV1()
                .withEventId(eventIdOf(alert).value())
                .withEventType(DEFINITION.eventType())
                .withSchemaVersion(DEFINITION.schemaVersion())
                .withOccurredAt(alert.detectedAt())
                .withCorrelationId(alert.alertId().toString())
                .withActorUserId(ACTOR)
                .withPayload(payload(alert)));
    }

    private static AmlAlertRaisedPayloadV1 payload(Alert alert) {
        return new AmlAlertRaisedPayloadV1()
                .withAlertId(alert.alertId().value())
                .withRuleId(alert.rule().ruleId().toString())
                .withRuleVersion(alert.rule().version().number())
                .withParameterDigest(alert.parameterDigest().hex())
                .withAccountId(alert.accountId().value())
                .withTriggeringEventIds(alert.triggeringEvents().stream().map(EventId::value).toList())
                .withTransferIds(alert.transfers().stream().map(TransferId::value).toList())
                .withWindowFrom(alert.window().from())
                .withWindowUntil(alert.window().until())
                .withTransferCount(alert.transferCount())
                .withTotalAmount(amount(alert.totalAmount()))
                .withThresholdAmount(amount(alert.thresholdAmount()))
                .withScore(alert.score().toString());
    }

    private static MonetaryAmountV1 amount(Money money) {
        return new MonetaryAmountV1().withAmount(money.amount().toPlainString())
                .withCurrency(money.currency().getCurrencyCode());
    }
}
