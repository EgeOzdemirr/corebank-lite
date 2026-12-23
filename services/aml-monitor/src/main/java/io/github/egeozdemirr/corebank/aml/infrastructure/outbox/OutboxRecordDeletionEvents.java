package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.application.RecordDeletionEvents;
import io.github.egeozdemirr.corebank.aml.domain.casework.DecidedRecord;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordDeletion;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlCaseRecordDeletedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlCaseRecordDeletedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores each deleted record in the outbox (ADR-0007, ADR-0034), keyed like the events of its case or alert. MANDATORY:
 * a record that went without its event would look like one that was made to disappear.
 */
@Component
class OutboxRecordDeletionEvents implements RecordDeletionEvents {

    private static final EventCatalog DEFINITION = EventCatalog.AML_CASE_RECORD_DELETED_V1;
    private static final String CASE = "AmlCase";
    private static final String ALERT = "AmlAlert";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxRecordDeletionEvents(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleted(RecordDeletion deletion) {
        UUID eventId = UUID.randomUUID();
        AmlCaseRecordDeletedV1 event = new AmlCaseRecordDeletedV1()
                .withEventId(eventId)
                .withEventType(DEFINITION.eventType())
                .withSchemaVersion(DEFINITION.schemaVersion())
                .withOccurredAt(deletion.deletedAt())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(ActorId.CASE_RETENTION.value())
                .withPayload(payload(deletion));
        switch (deletion.deleted()) {
            case DecidedRecord.ClosedCase closed -> append(deletion, event, CASE, closed.id().value());
            case DecidedRecord.DismissedAlert dismissed -> append(deletion, event, ALERT, dismissed.id().value());
        }
    }

    private void append(RecordDeletion deletion, AmlCaseRecordDeletedV1 event, String aggregateType,
                        UUID aggregateId) {
        writer.append(new OutboxMessage(event.getEventId(), DEFINITION.eventType(), DEFINITION.schemaVersion(),
                DEFINITION.topic(), deletion.account().toString(), aggregateType, aggregateId,
                jsonMapper.writeValueAsString(event), deletion.deletedAt()));
    }

    private static AmlCaseRecordDeletedPayloadV1 payload(RecordDeletion deletion) {
        AmlCaseRecordDeletedPayloadV1 payload = new AmlCaseRecordDeletedPayloadV1()
                .withAccountId(deletion.account().value())
                .withDecidedAt(deletion.decidedAt())
                .withDeletedAt(deletion.deletedAt());
        return switch (deletion.deleted()) {
            case DecidedRecord.ClosedCase closed -> payload
                    .withRecordType(AmlCaseRecordDeletedPayloadV1.RecordType.CASE)
                    .withCaseId(closed.id().value());
            case DecidedRecord.DismissedAlert dismissed -> payload
                    .withRecordType(AmlCaseRecordDeletedPayloadV1.RecordType.DISMISSED_ALERT)
                    .withAlertId(dismissed.id().value());
        };
    }
}
