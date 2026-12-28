package io.github.egeozdemirr.corebank.audit.infrastructure.viewing;

import io.github.egeozdemirr.corebank.audit.application.AuditTrailRead;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReadMessages;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.infrastructure.message.RecordMessage;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The message of an {@code AuditRecordsRead} record: the envelope's fields and a payload, as in a published event, so a
 * viewer reads it like any other. Stored encrypted like any other, too: a filter is what somebody typed.
 */
@Component
class JsonAuditTrailReadMessages implements AuditTrailReadMessages {

    private final JsonMapper jsonMapper;

    JsonAuditTrailReadMessages(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String messageOf(EventEnvelope envelope, AuditTrailRead read) {
        ObjectNode message = RecordMessage.of(jsonMapper, envelope);
        ObjectNode payload = message.putObject("payload")
                .put("reason", read.reason().name())
                .put("filterCorrelationId", read.filter().correlationId())
                .put("filterEventType", read.filter().eventType())
                .put("upTo", read.upTo())
                .put("page", read.page().page())
                .put("size", read.page().size())
                .put("returned", read.returned())
                .put("totalRecords", read.totalRecords());
        read.filter().subjectIfRestricted()
                .ifPresent(subject -> payload.put(fieldOf(subject.type()), subject.id().toString()));
        return jsonMapper.writeValueAsString(message);
    }

    /** A field per type, so that the record of a search is indexed by the same rules as any other (ADR-0039). */
    private static String fieldOf(SubjectType type) {
        return switch (type) {
            case ACCOUNT -> "filterAccountId";
            case TRANSFER -> "filterTransferId";
            case CUSTOMER -> "filterCustomerId";
            case ALERT -> "filterAlertId";
            case CASE -> "filterCaseId";
            case WHITELIST_ENTRY -> "filterWhitelistEntryId";
        };
    }
}
