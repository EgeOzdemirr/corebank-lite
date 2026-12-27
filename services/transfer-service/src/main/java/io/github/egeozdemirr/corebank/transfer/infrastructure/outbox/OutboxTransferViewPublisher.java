package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferViewedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferViewedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import io.github.egeozdemirr.corebank.transfer.application.TransferView;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferViewPublisher;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.transfer.infrastructure.context.RequestContext;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Translates looks at transfers and reversals into their contract and stores them, encrypted, in the outbox (ADR-0037).
 * Keyed by whoever looked: a page of a list is about many accounts. The row names no transfer as its aggregate for the
 * same reason.
 */
@Component
class OutboxTransferViewPublisher implements TransferViewPublisher {

    private static final String VIEW_AGGREGATE = "TransferView";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxTransferViewPublisher(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    /** MANDATORY: the row belongs to the transaction that reads what is shown. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(TransferView view) {
        EventCatalog definition = EventCatalog.TRANSFER_VIEWED_V1;
        UUID eventId = UUID.randomUUID();
        String viewer = view.viewer().requester().user().value();
        TransferViewedV1 message = new TransferViewedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(view.viewedAt())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(viewer)
                .withPayload(payloadOf(view));

        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(), definition.topic(),
                viewer, VIEW_AGGREGATE, eventId, jsonMapper.writeValueAsString(message), view.viewedAt()));
    }

    private static TransferViewedPayloadV1 payloadOf(TransferView view) {
        return new TransferViewedPayloadV1()
                .withResource(TransferViewedPayloadV1.Resource.valueOf(view.items().resource().name()))
                .withOutcome(TransferViewedPayloadV1.Outcome.valueOf(view.outcome().name()))
                .withReasonCode(Optional.ofNullable(view.viewer().reason()).map(ViewReason::name).orElse(null))
                .withTransferIds(view.items().transfers().stream().map(TransferId::value).toList())
                .withReversalIds(view.items().reversals().stream().map(ReversalId::value).toList());
    }
}
