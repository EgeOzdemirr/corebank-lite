package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.application.WhitelistEvents;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.NoteReveal;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.aml.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedPayloadV1.ReasonCode;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedPayloadV1.Status;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistNoteRevealedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistNoteRevealedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Translates what happens to the whitelist into the published contracts and stores it in the outbox (ADR-0007,
 * ADR-0031). Both events are keyed by the match's grouping key: detection looks an entry up by it, and the compacted
 * whitelist topic keeps the latest state per key. MANDATORY: an outbox row written outside the business transaction
 * breaks the outbox.
 */
@Component
class OutboxWhitelistEvents implements WhitelistEvents {

    private static final String AGGREGATE = "SanctionsWhitelistEntry";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxWhitelistEvents(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void changed(WhitelistEntry entry) {
        EventCatalog definition = EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1;
        UUID eventId = UUID.randomUUID();
        StaffAction action = entry.latestAction();
        append(definition, eventId, entry.subject().match(), entry.id(), action, new AmlWhitelistEntryChangedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(action.at())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(action.by().value())
                .withPayload(payload(entry)));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void noteRevealed(NoteReveal reveal) {
        EventCatalog definition = EventCatalog.AML_WHITELIST_NOTE_REVEALED_V1;
        UUID eventId = UUID.randomUUID();
        append(definition, eventId, reveal.match(), reveal.entry(), reveal.opened(), new AmlWhitelistNoteRevealedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(reveal.opened().at())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(reveal.opened().by().value())
                .withPayload(new AmlWhitelistNoteRevealedPayloadV1()
                        .withWhitelistEntryId(reveal.entry().value())
                        .withGroupingKey(reveal.match().toString())
                        .withReasonCode(AmlWhitelistNoteRevealedPayloadV1.ReasonCode.valueOf(reveal.reason().name()))
                        .withRevealedAt(reveal.opened().at())));
    }

    private static AmlWhitelistEntryChangedPayloadV1 payload(WhitelistEntry entry) {
        WhitelistSubject subject = entry.subject();
        AmlWhitelistEntryChangedPayloadV1 payload = new AmlWhitelistEntryChangedPayloadV1()
                .withWhitelistEntryId(entry.id().value())
                .withGroupingKey(subject.match().toString())
                .withAccountId(subject.match().account().value())
                .withListSource(subject.match().source().name())
                .withListEntryId(subject.match().entry().value())
                .withListVersionId(subject.listVersion().value())
                .withListEntryDigest(subject.listedEntry().hex())
                .withAlertId(subject.alert().value())
                .withStatus(Status.valueOf(entry.status().name()))
                .withReasonCode(ReasonCode.valueOf(entry.reason().name()))
                .withValidityDays(entry.validity().days())
                .withProposedBy(entry.proposed().by().value())
                .withProposedAt(entry.proposed().at());
        entry.decided().ifPresent(decision -> payload.withDecidedBy(decision.by().value())
                .withDecidedAt(decision.at()));
        entry.revoked().ifPresent(revocation -> payload.withRevokedBy(revocation.by().value())
                .withRevokedAt(revocation.at()));
        entry.endsAt().ifPresent(payload::setEndsAt);
        return payload;
    }

    private void append(EventCatalog definition, UUID eventId, MatchGroupingKey key, WhitelistEntryId entry,
                        StaffAction action, Object message) {
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), key.toString(), AGGREGATE, entry.value(),
                jsonMapper.writeValueAsString(message), action.at()));
    }
}
