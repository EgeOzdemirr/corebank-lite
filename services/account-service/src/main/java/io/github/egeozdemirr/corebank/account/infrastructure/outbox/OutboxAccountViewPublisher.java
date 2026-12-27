package io.github.egeozdemirr.corebank.account.infrastructure.outbox;

import io.github.egeozdemirr.corebank.account.application.AccountView;
import io.github.egeozdemirr.corebank.account.application.port.AccountViewPublisher;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.account.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.accounts.AccountViewedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.accounts.AccountViewedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Translates looks at accounts into their contract and stores them in the outbox (ADR-0037). Keyed by whoever looked:
 * a page of the list is about many accounts. The row names no account as its aggregate for the same reason.
 */
@Component
class OutboxAccountViewPublisher implements AccountViewPublisher {

    private static final String VIEW_AGGREGATE = "AccountView";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxAccountViewPublisher(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    /** MANDATORY: the row belongs to the transaction that reads what is shown. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(AccountView view) {
        EventCatalog definition = EventCatalog.ACCOUNT_VIEWED_V1;
        UUID eventId = UUID.randomUUID();
        String viewer = view.viewer().requester().actorUserId();
        AccountViewedV1 message = new AccountViewedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(view.viewedAt())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(viewer)
                .withPayload(new AccountViewedPayloadV1()
                        .withResource(AccountViewedPayloadV1.Resource.valueOf(view.resource().name()))
                        .withOutcome(AccountViewedPayloadV1.Outcome.valueOf(view.outcome().name()))
                        .withReasonCode(Optional.ofNullable(view.viewer().reason()).map(ViewReason::name).orElse(null))
                        .withAccountIds(view.accounts().stream().map(AccountId::value).toList()));

        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(), definition.topic(),
                viewer, VIEW_AGGREGATE, eventId, jsonMapper.writeValueAsString(message), view.viewedAt()));
    }
}
