package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox;

import io.github.egeozdemirr.corebank.transfer.application.port.ReversalEventPublisher;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalEvent;
import io.github.egeozdemirr.corebank.transfer.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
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

    private final OutboxEventJpaRepository repository;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;
    private final FieldCipher cipher;
    private final CurrentTraceParent traceParent;

    OutboxReversalEventPublisher(OutboxEventJpaRepository repository, JsonMapper jsonMapper,
                                 RequestContext requestContext, FieldCipher cipher,
                                 CurrentTraceParent traceParent) {
        this.repository = repository;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
        this.cipher = cipher;
        this.traceParent = traceParent;
    }

    /** MANDATORY: an outbox row written outside the business transaction would break the outbox guarantee. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(ReversalEvent event) {
        UUID eventId = UUID.randomUUID();
        Object message = ReversalEventMapper.toMessage(event, eventId, requestContext.correlationId(),
                requestContext.actorUserId());
        byte[] payload = cipher.encrypt(jsonMapper.writeValueAsString(message), ProtectedColumn.OUTBOX_EVENT_PAYLOAD,
                eventId);
        repository.save(new OutboxEventJpaEntity(eventId, ReversalEventMapper.definitionOf(event), REVERSAL_AGGREGATE,
                event.details().reversalId().value(), event.details().order().source().accountId().toString(),
                payload, event.occurredAt(), traceParent.value().orElse(null)));
    }
}
