package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.application.WhitelistEvents;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.NoteReveal;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.aml.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedPayloadV1.ReasonCode;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedPayloadV1.Status;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistNoteRevealedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistNoteRevealedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.time.Instant;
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

    /** Who announces an entry's state again: a job, not whoever decided on the entry (ADR-0008). */
    static final String RESTATING_ACTOR = "system:aml-whitelist-restatement";
    private static final String AGGREGATE = "SanctionsWhitelistEntry";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;
    private final RevealMetrics revealMetrics;

    OutboxWhitelistEvents(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext,
                          RevealMetrics revealMetrics) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
        this.revealMetrics = revealMetrics;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void changed(WhitelistEntry entry) {
        StaffAction action = entry.latestAction();
        announce(entry, action.by().value(), action.at());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void restated(WhitelistEntry entry, Instant at) {
        announce(entry, RESTATING_ACTOR, at);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void noteRevealed(NoteReveal reveal) {
        EventCatalog definition = EventCatalog.AML_WHITELIST_NOTE_REVEALED_V1;
        UUID eventId = UUID.randomUUID();
        append(definition, eventId, reveal.match(), reveal.entry(), reveal.opened().at(),
                new AmlWhitelistNoteRevealedV1()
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
        revealMetrics.revealed(RevealedData.WHITELIST_NOTE, reveal.reason());
    }

    private void announce(WhitelistEntry entry, String actor, Instant at) {
        EventCatalog definition = EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1;
        UUID eventId = UUID.randomUUID();
        append(definition, eventId, entry.subject().match(), entry.id(), at, new AmlWhitelistEntryChangedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(at)
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(actor)
                .withPayload(payload(entry)));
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
                        Instant occurredAt, Object message) {
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), key.toString(), AGGREGATE, entry.value(),
                jsonMapper.writeValueAsString(message), occurredAt));
    }
}
