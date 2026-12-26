package io.github.egeozdemirr.corebank.openbanking.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.consents.AccountInformationReadPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.AccountInformationReadPayloadV1.Resource;
import io.github.egeozdemirr.corebank.contracts.events.consents.AccountInformationReadV1;
import io.github.egeozdemirr.corebank.openbanking.application.InformationRead;
import io.github.egeozdemirr.corebank.openbanking.application.port.InformationReadPublisher;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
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
 * Translates account information reads into their contract and stores them in the outbox (ADR-0026). Keyed by the
 * consent, the one id every read has: a refused one may know neither a customer nor an account. The third party is the
 * actor. MANDATORY, like the other events: the row belongs to the recorder's transaction.
 */
@Component
class OutboxInformationReadPublisher implements InformationReadPublisher {

    private static final String CONSENT_AGGREGATE = "Consent";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxInformationReadPublisher(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(InformationRead read, String outcome, Instant readAt) {
        EventCatalog definition = EventCatalog.ACCOUNT_INFORMATION_READ_V1;
        UUID eventId = UUID.randomUUID();
        AccountInformationReadV1 message = new AccountInformationReadV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(readAt)
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(read.tpp().value())
                .withPayload(new AccountInformationReadPayloadV1()
                        .withConsentId(read.consent().value())
                        .withTppClientId(read.tpp().value())
                        .withCustomerId(read.customer().map(CustomerId::value).orElse(null))
                        .withResource(Resource.valueOf(read.resource().name()))
                        .withAccountIds(read.accounts().stream().map(AccountId::value).toList())
                        .withOutcome(outcome)
                        .withReadAt(readAt));
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(), definition.topic(),
                read.consent().toString(), CONSENT_AGGREGATE, read.consent().value(),
                jsonMapper.writeValueAsString(message), readAt));
    }
}
