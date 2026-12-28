package io.github.egeozdemirr.corebank.audit.infrastructure.viewing;

import io.github.egeozdemirr.corebank.audit.application.AuditTrailRead;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReadMessages;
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
        message.putObject("payload")
                .put("reason", read.reason().name())
                .put("filterCorrelationId", read.filter().correlationId())
                .put("filterEventType", read.filter().eventType())
                .put("upTo", read.upTo())
                .put("page", read.page().page())
                .put("size", read.page().size())
                .put("returned", read.returned())
                .put("totalRecords", read.totalRecords());
        return jsonMapper.writeValueAsString(message);
    }
}
