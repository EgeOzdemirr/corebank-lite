package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.common.TransferReversalDetailsV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalApprovedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalApprovedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalRejectedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalRejectedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalRequestedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalRequestedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversedV1;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalDetails;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalEvent;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversalApproved;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversalRejected;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversalRequested;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversed;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.UUID;

/** Translates reversal events into the published contracts (ADR-0016); the only place that knows both. */
final class ReversalEventMapper {

    private ReversalEventMapper() {
    }

    static EventCatalog definitionOf(ReversalEvent event) {
        return switch (event) {
            case TransferReversalRequested requested -> EventCatalog.TRANSFER_REVERSAL_REQUESTED_V1;
            case TransferReversalApproved approved -> EventCatalog.TRANSFER_REVERSAL_APPROVED_V1;
            case TransferReversalRejected rejected -> EventCatalog.TRANSFER_REVERSAL_REJECTED_V1;
            case TransferReversed reversed -> EventCatalog.TRANSFER_REVERSED_V1;
        };
    }

    /** The envelope's eventId, correlationId and actorUserId come from the caller. */
    static Object toMessage(ReversalEvent event, UUID eventId, String correlationId, String actorUserId) {
        EventCatalog definition = definitionOf(event);
        return switch (event) {
            case TransferReversalRequested requested -> new TransferReversalRequestedV1()
                    .withEventId(eventId).withEventType(definition.eventType())
                    .withSchemaVersion(definition.schemaVersion()).withOccurredAt(event.occurredAt())
                    .withCorrelationId(correlationId).withActorUserId(actorUserId)
                    .withPayload(details(new TransferReversalRequestedPayloadV1()
                            .withRequestedAt(requested.requestedAt()), event));
            case TransferReversalApproved approved -> new TransferReversalApprovedV1()
                    .withEventId(eventId).withEventType(definition.eventType())
                    .withSchemaVersion(definition.schemaVersion()).withOccurredAt(event.occurredAt())
                    .withCorrelationId(correlationId).withActorUserId(actorUserId)
                    .withPayload(details(new TransferReversalApprovedPayloadV1()
                            .withApprovedAt(approved.approvedAt()), event));
            case TransferReversalRejected rejected -> new TransferReversalRejectedV1()
                    .withEventId(eventId).withEventType(definition.eventType())
                    .withSchemaVersion(definition.schemaVersion()).withOccurredAt(event.occurredAt())
                    .withCorrelationId(correlationId).withActorUserId(actorUserId)
                    .withPayload(details(new TransferReversalRejectedPayloadV1()
                            .withRejectionCode(rejected.rejection().code())
                            .withRejectedAt(rejected.rejectedAt()), event));
            case TransferReversed reversed -> new TransferReversedV1()
                    .withEventId(eventId).withEventType(definition.eventType())
                    .withSchemaVersion(definition.schemaVersion()).withOccurredAt(event.occurredAt())
                    .withCorrelationId(correlationId).withActorUserId(actorUserId)
                    .withPayload(details(new TransferReversedPayloadV1()
                            // The compensating posting uses the reversal id as its posting id (ADR-0009).
                            .withPostingId(reversed.details().reversalId().value())
                            .withReversedAt(reversed.reversedAt()), event));
        };
    }

    /** The transfer's details unchanged, plus who asked for the reversal, why, and who decided it. */
    private static <T extends TransferReversalDetailsV1> T details(T payload, ReversalEvent event) {
        ReversalDetails details = event.details();
        TransferDetailsFields.fill(payload, details.transferId(), details.order(), details.originalChecker());
        payload.setReversalId(details.reversalId().value());
        payload.setReasonCode(TransferReversalDetailsV1.ReasonCode.valueOf(details.reason().name()));
        payload.setReversalRequesterUserId(details.requester().value());
        payload.setReversalCheckerUserId(details.checker().map(UserId::value).orElse(null));
        return payload;
    }
}
