package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.application.EvidenceEvents;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyReveal;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidenceKeyDestroyedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidenceKeyDestroyedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidenceKeyRevealedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidenceKeyRevealedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidencePackGeneratedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidencePackGeneratedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores what happens to evidence packs and their keys in the outbox (ADR-0007, ADR-0034), keyed like the case's steps.
 * MANDATORY: a digest announced outside the transaction could vouch for a pack that was never stored, and a key could
 * go without a trace.
 */
@Component
class OutboxEvidenceEvents implements EvidenceEvents {

    private static final String CASE = "AmlCase";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;
    private final RevealMetrics revealMetrics;

    OutboxEvidenceEvents(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext,
                         RevealMetrics revealMetrics) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
        this.revealMetrics = revealMetrics;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void generated(EvidencePack pack) {
        EventCatalog definition = EventCatalog.AML_EVIDENCE_PACK_GENERATED_V1;
        UUID eventId = UUID.randomUUID();
        StaffAction approval = pack.approval();
        AmlEvidencePackGeneratedV1 event = new AmlEvidencePackGeneratedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(approval.at())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(approval.by().value())
                .withPayload(new AmlEvidencePackGeneratedPayloadV1()
                        .withCaseId(pack.caseId().value())
                        .withAccountId(pack.account().value())
                        .withCaseVersion(pack.caseVersion())
                        .withManifestSha256(pack.manifestDigest().hex())
                        .withGeneratedAt(approval.at()));
        append(definition, eventId, pack.account(), pack.caseId(), event, approval.at());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void keyRevealed(KeyReveal reveal) {
        EventCatalog definition = EventCatalog.AML_EVIDENCE_KEY_REVEALED_V1;
        UUID eventId = UUID.randomUUID();
        StaffAction opened = reveal.opened();
        append(definition, eventId, reveal.account(), reveal.caseId(), new AmlEvidenceKeyRevealedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(opened.at())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(opened.by().value())
                .withPayload(new AmlEvidenceKeyRevealedPayloadV1()
                        .withCaseId(reveal.caseId().value())
                        .withAccountId(reveal.account().value())
                        .withPart(AmlEvidenceKeyRevealedPayloadV1.Part.valueOf(reveal.part().name()))
                        .withReasonCode(AmlEvidenceKeyRevealedPayloadV1.ReasonCode.valueOf(reveal.reason().name()))
                        .withRevealedAt(opened.at())), opened.at());
        revealMetrics.revealed(RevealedData.keyOf(reveal.part()), reveal.reason());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void keyDestroyed(KeyDestruction destruction) {
        EventCatalog definition = EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1;
        UUID eventId = UUID.randomUUID();
        append(definition, eventId, destruction.account(), destruction.caseId(), new AmlEvidenceKeyDestroyedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(destruction.destroyedAt())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(ActorId.CASE_RETENTION.value())
                .withPayload(new AmlEvidenceKeyDestroyedPayloadV1()
                        .withCaseId(destruction.caseId().value())
                        .withAccountId(destruction.account().value())
                        .withPart(AmlEvidenceKeyDestroyedPayloadV1.Part.valueOf(destruction.part().name()))
                        .withOutcome(AmlEvidenceKeyDestroyedPayloadV1.Outcome.valueOf(destruction.outcome().name()))
                        .withClosedAt(destruction.closedAt())
                        .withDestroyedAt(destruction.destroyedAt())), destruction.destroyedAt());
    }

    private void append(EventCatalog definition, UUID eventId, AccountId account, CaseId caseId, Object event,
                        Instant occurredAt) {
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), account.toString(), CASE, caseId.value(), jsonMapper.writeValueAsString(event),
                occurredAt));
    }
}
