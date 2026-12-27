package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.application.AmlView;
import io.github.egeozdemirr.corebank.aml.application.ViewEvents;
import io.github.egeozdemirr.corebank.aml.application.ViewedItems;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlViewedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlViewedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Translates looks at the monitoring's data into their contract and stores them in the outbox (ADR-0038). Keyed by
 * whoever looked: a page of a list is about many accounts. The row names no alert or case as its aggregate for the same
 * reason.
 */
@Component
class OutboxViewEvents implements ViewEvents {

    private static final String VIEW = "AmlView";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxViewEvents(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    /** MANDATORY: the row belongs to the transaction that reads what is shown. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void viewed(AmlView view) {
        EventCatalog definition = EventCatalog.AML_VIEWED_V1;
        UUID eventId = UUID.randomUUID();
        String viewer = view.viewed().by().value();
        Instant viewedAt = view.viewed().at();
        AmlViewedV1 event = new AmlViewedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(viewedAt)
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(viewer)
                .withPayload(payloadOf(view));
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), viewer, VIEW, eventId, jsonMapper.writeValueAsString(event), viewedAt));
    }

    private static AmlViewedPayloadV1 payloadOf(AmlView view) {
        ViewedItems items = view.items();
        return new AmlViewedPayloadV1()
                .withResource(AmlViewedPayloadV1.Resource.valueOf(items.resource().name()))
                .withReasonCode(AmlViewedPayloadV1.ReasonCode.valueOf(view.reason().name()))
                .withAlertIds(items.alerts().stream().map(AlertId::value).toList())
                .withCaseIds(items.cases().stream().map(CaseId::value).toList())
                .withAccountIds(items.accounts().stream().map(AccountId::value).toList())
                .withCustomerIds(items.customers().stream().map(CustomerId::value).toList())
                .withWhitelistEntryIds(items.whitelistEntries().stream().map(WhitelistEntryId::value).toList());
    }
}
