package io.github.egeozdemirr.corebank.openbanking.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.payments.PaymentClosedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.payments.PaymentClosedV1;
import io.github.egeozdemirr.corebank.contracts.events.payments.PaymentInitiatedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.payments.PaymentInitiatedV1;
import io.github.egeozdemirr.corebank.openbanking.application.Actor;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentEventPublisher;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentInitiated;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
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
 * Translates payment events into the published contracts and stores them in the outbox (ADR-0026). Keyed by the
 * debtor account, like every event about money leaving an account, so a payment's events stay in order with each
 * other. Identifiers only: the payee never leaves this service in an event. MANDATORY: an outbox row written outside
 * the business transaction breaks the outbox.
 */
@Component
class OutboxPaymentEventPublisher implements PaymentEventPublisher {

    private static final String PAYMENT_AGGREGATE = "Payment";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxPaymentEventPublisher(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(PaymentInitiated event, Actor actor) {
        EventCatalog definition = EventCatalog.PAYMENT_INITIATED_V1;
        UUID eventId = UUID.randomUUID();
        PaymentRequest request = event.request();
        PaymentInitiatedV1 message = new PaymentInitiatedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(event.initiatedAt())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(actor.principal())
                .withPayload(new PaymentInitiatedPayloadV1()
                        .withPaymentId(event.paymentId().value())
                        .withConsentId(request.consentId().value())
                        .withTppClientId(request.tppClientId().value())
                        .withCustomerId(request.customerId().value())
                        .withDebtorAccountId(request.debtorAccountId().value())
                        .withTransferId(event.transferId().value())
                        .withInitiatedAt(event.initiatedAt()));
        append(definition, eventId, request, event.paymentId(), message, event.initiatedAt());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(PaymentClosed event, Actor actor) {
        EventCatalog definition = EventCatalog.PAYMENT_CLOSED_V1;
        UUID eventId = UUID.randomUUID();
        PaymentRequest request = event.request();
        PaymentClosedV1 message = new PaymentClosedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(event.closedAt())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(actor.principal())
                .withPayload(new PaymentClosedPayloadV1()
                        .withPaymentId(event.paymentId().value())
                        .withConsentId(request.consentId().value())
                        .withTppClientId(request.tppClientId().value())
                        .withCustomerId(request.customerId().value())
                        .withDebtorAccountId(request.debtorAccountId().value())
                        .withReason(PaymentClosedPayloadV1.Reason.valueOf(event.reason().name()))
                        .withFailureReason(event.failure().map(FailureReason::code).orElse(null))
                        .withPreviousStatus(PaymentClosedPayloadV1.PreviousStatus.valueOf(
                                event.previousStatus().name()))
                        .withClosedAt(event.closedAt()));
        append(definition, eventId, request, event.paymentId(), message, event.closedAt());
    }

    private void append(EventCatalog definition, UUID eventId, PaymentRequest request, PaymentId payment,
                        Object message, Instant occurredAt) {
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(), definition.topic(),
                request.debtorAccountId().toString(), PAYMENT_AGGREGATE, payment.value(),
                jsonMapper.writeValueAsString(message), occurredAt));
    }
}
