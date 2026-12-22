package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.NameBasedUuid;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.SuppressedMatch;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlMatchSuppressedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlMatchSuppressedV1;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes a suppressed match as an {@code AmlMatchSuppressed} v1 event (ADR-0031), with the alert it would have been and
 * the approval that covered it. Its event id is derived from the alert's id, as a raised alert's is.
 */
final class SuppressionMessages {

    private static final EventCatalog DEFINITION = EventCatalog.AML_MATCH_SUPPRESSED_V1;

    private final JsonMapper jsonMapper;

    SuppressionMessages(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    static EventId eventIdOf(SuppressedMatch suppressed) {
        return new EventId(NameBasedUuid.of(DEFINITION.eventType() + "\n" + suppressed.alert().alert().alertId()));
    }

    byte[] write(SuppressedMatch suppressed) {
        Alert alert = suppressed.alert().alert();
        return jsonMapper.writeValueAsBytes(new AmlMatchSuppressedV1()
                .withEventId(eventIdOf(suppressed).value())
                .withEventType(DEFINITION.eventType())
                .withSchemaVersion(DEFINITION.schemaVersion())
                .withOccurredAt(alert.detectedAt())
                .withCorrelationId(alert.alertId().toString())
                .withActorUserId(AlertMessages.ACTOR)
                .withPayload(payload(suppressed, alert)));
    }

    private static AmlMatchSuppressedPayloadV1 payload(SuppressedMatch suppressed, Alert alert) {
        SanctionsMatch match = suppressed.alert().match();
        return new AmlMatchSuppressedPayloadV1()
                .withAlertId(alert.alertId().value())
                .withRuleId(alert.rule().ruleId().toString())
                .withRuleVersion(alert.rule().version().number())
                .withParameterDigest(alert.parameterDigest().hex())
                .withAccountId(alert.accountId().value())
                .withTriggeringEventIds(AlertFacts.triggeringEventIds(alert))
                .withTransferIds(AlertFacts.transferIds(alert))
                .withGroupingKey(suppressed.alert().groupingKey().toString())
                .withListSource(match.source().name())
                .withListVersionId(match.listVersion().value())
                .withListEntryId(match.entry().value())
                .withSimilarity(match.similarity().toString())
                .withWhitelistEntryId(suppressed.approval().entry().value())
                .withApprovedBy(suppressed.approval().approvedBy().value());
    }
}
