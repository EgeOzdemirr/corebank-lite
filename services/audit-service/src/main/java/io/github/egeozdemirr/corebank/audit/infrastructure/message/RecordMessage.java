package io.github.egeozdemirr.corebank.audit.infrastructure.message;

import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The message of a record this service writes itself: the envelope's fields first, as in every published event. */
public final class RecordMessage {

    private RecordMessage() {
    }

    /** A message without its payload, which the caller adds. */
    public static ObjectNode of(JsonMapper jsonMapper, EventEnvelope envelope) {
        return jsonMapper.createObjectNode()
                .put("eventId", envelope.eventId().toString())
                .put("eventType", envelope.eventType())
                .put("schemaVersion", envelope.schemaVersion())
                .put("occurredAt", envelope.occurredAt().toString())
                .put("correlationId", envelope.correlationId())
                .put("actorUserId", envelope.actorUserId());
    }
}
