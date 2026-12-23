package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.NameBasedUuid;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertRaisedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertRaisedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlSanctionsMatchV1;
import io.github.egeozdemirr.corebank.contracts.events.common.MonetaryAmountV1;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an alert as an {@code AmlAlertRaised} v1 event (ADR-0001, ADR-0028). Its event id is derived from the alert
 * id, so the same alert is the same event; detection is work no user requested, so the actor is a system actor,
 * {@value #ACTOR} unless another is named (ADR-0008), and an alert starts its own correlation, named by the alert id.
 */
public final class AlertMessages {

    static final String ACTOR = "system:aml-detection";
    private static final EventCatalog DEFINITION = EventCatalog.AML_ALERT_RAISED_V1;

    private final JsonMapper jsonMapper;
    private final String actor;

    /** The alerts detection raises. */
    AlertMessages(JsonMapper jsonMapper) {
        this(jsonMapper, ACTOR);
    }

    private AlertMessages(JsonMapper jsonMapper, String actor) {
        this.jsonMapper = jsonMapper;
        this.actor = actor;
    }

    /** The alerts another system actor raises (ADR-0008). */
    public static AlertMessages raisedBy(String actor, JsonMapper jsonMapper) {
        return new AlertMessages(jsonMapper, actor);
    }

    static EventId eventIdOf(Alert alert) {
        return new EventId(NameBasedUuid.of(DEFINITION.eventType() + "\n" + alert.alertId()));
    }

    public static EventId eventIdOf(SanctionsAlert sanctionsAlert) {
        return eventIdOf(sanctionsAlert.alert());
    }

    byte[] write(Alert alert) {
        return write(alert, payload(alert));
    }

    /** An R05 alert with the entry it matched: ids and the similarity, never a name (ADR-0031). */
    public byte[] write(SanctionsAlert sanctionsAlert) {
        SanctionsMatch match = sanctionsAlert.match();
        AmlSanctionsMatchV1 matched = new AmlSanctionsMatchV1()
                .withGroupingKey(sanctionsAlert.groupingKey().toString())
                .withListSource(match.source().name())
                .withListVersionId(match.listVersion().value())
                .withListEntryId(match.entry().value())
                .withSimilarity(match.similarity().toString());
        return write(sanctionsAlert.alert(), payload(sanctionsAlert.alert()).withSanctionsMatch(matched));
    }

    private byte[] write(Alert alert, AmlAlertRaisedPayloadV1 payload) {
        return jsonMapper.writeValueAsBytes(new AmlAlertRaisedV1()
                .withEventId(eventIdOf(alert).value())
                .withEventType(DEFINITION.eventType())
                .withSchemaVersion(DEFINITION.schemaVersion())
                .withOccurredAt(alert.detectedAt())
                .withCorrelationId(alert.alertId().toString())
                .withActorUserId(actor)
                .withPayload(payload));
    }

    private static AmlAlertRaisedPayloadV1 payload(Alert alert) {
        return new AmlAlertRaisedPayloadV1()
                .withAlertId(alert.alertId().value())
                .withRuleId(alert.rule().ruleId().toString())
                .withRuleVersion(alert.rule().version().number())
                .withParameterDigest(alert.parameterDigest().hex())
                .withAccountId(alert.accountId().value())
                .withTriggeringEventIds(AlertFacts.triggeringEventIds(alert))
                .withTransferIds(AlertFacts.transferIds(alert))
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
