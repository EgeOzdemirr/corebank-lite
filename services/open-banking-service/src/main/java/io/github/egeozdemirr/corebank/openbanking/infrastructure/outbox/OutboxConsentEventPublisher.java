package io.github.egeozdemirr.corebank.openbanking.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.consents.ConsentClosedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.ConsentClosedV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.ConsentGrantedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.ConsentGrantedV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.Scope;
import io.github.egeozdemirr.corebank.openbanking.application.Actor;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentEventPublisher;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentGranted;
import io.github.egeozdemirr.corebank.openbanking.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Translates consent events into the published contracts and stores them in the outbox. Every consent event is keyed
 * by the customer, not an account: one consent covers several accounts, and a customer's consent events stay in order
 * on each topic (ADR-0026). MANDATORY: an outbox row written outside the business transaction breaks the outbox.
 */
@Component
class OutboxConsentEventPublisher implements ConsentEventPublisher {

    private static final String CONSENT_AGGREGATE = "Consent";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxConsentEventPublisher(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(ConsentGranted event, Actor actor) {
        EventCatalog definition = EventCatalog.CONSENT_GRANTED_V1;
        UUID eventId = UUID.randomUUID();
        ConsentGrantedV1 message = new ConsentGrantedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(event.grantedAt())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(actor.principal())
                .withPayload(new ConsentGrantedPayloadV1()
                        .withConsentId(event.consentId().value())
                        .withCustomerId(event.customerId().value())
                        .withTppClientId(event.tppClientId().value())
                        .withScopes(event.scopes().stream().map(scope -> Scope.valueOf(scope.name())).toList())
                        .withAccountIds(event.accountIds().stream().map(AccountId::value).toList())
                        .withValidUntil(event.validUntil())
                        .withGrantedAt(event.grantedAt()));
        append(definition, eventId, event.customerId(), event.consentId(), message, event.grantedAt());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(ConsentClosed event, Actor actor) {
        EventCatalog definition = EventCatalog.CONSENT_CLOSED_V1;
        UUID eventId = UUID.randomUUID();
        ConsentClosedV1 message = new ConsentClosedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(event.closedAt())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(actor.principal())
                .withPayload(new ConsentClosedPayloadV1()
                        .withConsentId(event.consentId().value())
                        .withCustomerId(event.customerId().value())
                        .withTppClientId(event.tppClientId().value())
                        .withReason(ConsentClosedPayloadV1.Reason.valueOf(event.reason().name()))
                        .withPreviousStatus(ConsentClosedPayloadV1.PreviousStatus.valueOf(
                                event.previousStatus().name()))
                        .withClosedAt(event.closedAt()));
        append(definition, eventId, event.customerId(), event.consentId(), message, event.closedAt());
    }

    private void append(EventCatalog definition, UUID eventId, CustomerId customer, ConsentId consent, Object message,
                        Instant occurredAt) {
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(), definition.topic(),
                customer.toString(), CONSENT_AGGREGATE, consent.value(), jsonMapper.writeValueAsString(message),
                occurredAt));
    }
}
