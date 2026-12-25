package io.github.egeozdemirr.corebank.itgc.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidenceKeyDestroyedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidenceKeyDestroyedV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidenceKeyRevealedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidenceKeyRevealedPayloadV1.ReasonCode;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidenceKeyRevealedV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidencePackGeneratedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidencePackGeneratedV1;
import io.github.egeozdemirr.corebank.itgc.application.EvidencePackEvents;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyDestruction;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyReveal;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores what happens to evidence packs and their keys in the outbox (ADR-0007, ADR-0034), keyed by the pack, whose id
 * is the correlation id too. MANDATORY: a digest announced outside the transaction could vouch for a pack that was
 * never stored, and a key could go without a trace.
 */
@Component
class OutboxEvidencePackEvents implements EvidencePackEvents {

    private static final String EVIDENCE_PACK = "EvidencePack";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;

    OutboxEvidencePackEvents(OutboxWriter writer, JsonMapper jsonMapper) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void generated(PackSummary pack) {
        EventCatalog definition = EventCatalog.ITGC_EVIDENCE_PACK_GENERATED_V1;
        UUID eventId = UUID.randomUUID();
        append(definition, eventId, pack.id(), pack.createdAt(), new ItgcEvidencePackGeneratedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(pack.createdAt())
                .withCorrelationId(pack.id().toString())
                .withActorUserId(pack.createdBy())
                .withPayload(new ItgcEvidencePackGeneratedPayloadV1()
                        .withPackId(pack.id())
                        .withAuditPeriodVersion(pack.periodVersion())
                        .withCoversFrom(pack.coversFrom())
                        .withManifestSha256(pack.manifestSha256())
                        .withGeneratedAt(pack.createdAt())));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void keyRevealed(KeyReveal reveal) {
        EventCatalog definition = EventCatalog.ITGC_EVIDENCE_KEY_REVEALED_V1;
        UUID eventId = UUID.randomUUID();
        append(definition, eventId, reveal.packId(), reveal.at(), new ItgcEvidenceKeyRevealedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(reveal.at())
                .withCorrelationId(reveal.packId().toString())
                .withActorUserId(reveal.givenTo())
                .withPayload(new ItgcEvidenceKeyRevealedPayloadV1()
                        .withPackId(reveal.packId())
                        .withReasonCode(ReasonCode.valueOf(reveal.reason().name()))
                        .withRevealedAt(reveal.at())));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void keyDestroyed(KeyDestruction destruction) {
        EventCatalog definition = EventCatalog.ITGC_EVIDENCE_KEY_DESTROYED_V1;
        UUID eventId = UUID.randomUUID();
        append(definition, eventId, destruction.packId(), destruction.at(), new ItgcEvidenceKeyDestroyedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(destruction.at())
                .withCorrelationId(destruction.packId().toString())
                .withActorUserId(KeyDestruction.ACTOR)
                .withPayload(new ItgcEvidenceKeyDestroyedPayloadV1()
                        .withPackId(destruction.packId())
                        .withPackGeneratedAt(destruction.packCreatedAt())
                        .withDestroyedAt(destruction.at())));
    }

    private void append(EventCatalog definition, UUID eventId, UUID packId, Instant occurredAt, Object event) {
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), packId.toString(), EVIDENCE_PACK, packId, jsonMapper.writeValueAsString(event),
                occurredAt));
    }
}
