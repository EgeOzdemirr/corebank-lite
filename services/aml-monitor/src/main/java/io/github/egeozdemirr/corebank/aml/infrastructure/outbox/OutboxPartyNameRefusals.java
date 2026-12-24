package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.application.PartyNameRefusals;
import io.github.egeozdemirr.corebank.aml.domain.casework.NoteSubject;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyNameRefusal;
import io.github.egeozdemirr.corebank.aml.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlPartyNameRefusedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlPartyNameRefusedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores refused notes in the outbox (ADR-0007, ADR-0034), keyed by the account of the alert or case. MANDATORY: the
 * refusal has a transaction of its own, which the outbox row must be in.
 */
@Component
class OutboxPartyNameRefusals implements PartyNameRefusals {

    private static final EventCatalog DEFINITION = EventCatalog.AML_PARTY_NAME_REFUSED_V1;
    private static final String ALERT = "AmlAlert";
    private static final String CASE = "AmlCase";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxPartyNameRefusals(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void refused(PartyNameRefusal refusal) {
        AmlPartyNameRefusedPayloadV1 payload = new AmlPartyNameRefusedPayloadV1().withRefusedAt(refusal.at());
        switch (refusal.subject()) {
            case NoteSubject.OfAlert about -> append(refusal, ALERT, about.alert().value(),
                    payload.withAlertId(about.alert().value()));
            case NoteSubject.OfCase about -> append(refusal, CASE, about.caseId().value(),
                    payload.withCaseId(about.caseId().value()));
        }
    }

    private void append(PartyNameRefusal refusal, String aggregate, UUID aggregateId,
                        AmlPartyNameRefusedPayloadV1 payload) {
        UUID eventId = UUID.randomUUID();
        AmlPartyNameRefusedV1 event = new AmlPartyNameRefusedV1()
                .withEventId(eventId)
                .withEventType(DEFINITION.eventType())
                .withSchemaVersion(DEFINITION.schemaVersion())
                .withOccurredAt(refusal.at())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(refusal.writer().value())
                .withPayload(payload);
        writer.append(new OutboxMessage(eventId, DEFINITION.eventType(), DEFINITION.schemaVersion(),
                DEFINITION.topic(), refusal.subject().account().toString(), aggregate, aggregateId,
                jsonMapper.writeValueAsString(event), refusal.at()));
    }
}
