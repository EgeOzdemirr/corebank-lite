package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalEventPublisher;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalEvent;
import io.github.egeozdemirr.corebank.transfer.infrastructure.context.RequestContext;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores reversal events, encrypted, in the outbox. They are partitioned by the reversed transfer's source account,
 * like the transfer's own events, so a transfer's reversal events follow them in order (ADR-0016).
 */
@Component
class OutboxReversalEventPublisher implements ReversalEventPublisher {

    private static final String REVERSAL_AGGREGATE = "TransferReversal";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxReversalEventPublisher(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    /** MANDATORY: an outbox row written outside the business transaction would break the outbox guarantee. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(ReversalEvent event) {
        UUID eventId = UUID.randomUUID();
        Object message = ReversalEventMapper.toMessage(event, eventId, requestContext.correlationId(),
                requestContext.actorUserId());
        EventCatalog definition = ReversalEventMapper.definitionOf(event);
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(), definition.topic(),
                event.details().order().source().accountId().toString(), REVERSAL_AGGREGATE,
                event.details().reversalId().value(), jsonMapper.writeValueAsString(message), event.occurredAt()));
    }
}
