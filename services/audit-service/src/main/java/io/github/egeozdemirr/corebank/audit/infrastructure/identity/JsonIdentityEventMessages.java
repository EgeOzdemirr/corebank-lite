package io.github.egeozdemirr.corebank.audit.infrastructure.identity;

import io.github.egeozdemirr.corebank.audit.application.port.IdentityEventMessages;
import io.github.egeozdemirr.corebank.audit.domain.identity.AdministrationEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.MissingEvents;
import io.github.egeozdemirr.corebank.audit.domain.identity.UserEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import java.time.Instant;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** The envelope's fields and a payload, as in a published event, so a viewer reads these records like any other. */
@Component
class JsonIdentityEventMessages implements IdentityEventMessages {

    private final JsonMapper jsonMapper;

    JsonIdentityEventMessages(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String messageOf(EventEnvelope envelope, IdentityEvent event) {
        ObjectNode message = messageWith(envelope);
        ObjectNode payload = message.putObject("payload");
        switch (event) {
            case UserEvent user -> payload.put("type", user.type()).put("error", user.error())
                    .put("clientId", user.clientId());
            case AdministrationEvent administration -> describe(administration, payload);
        }
        return jsonMapper.writeValueAsString(message);
    }

    @Override
    public String messageOf(EventEnvelope envelope, MissingEvents missing) {
        ObjectNode message = messageWith(envelope);
        message.putObject("payload")
                .put("source", missing.source().name())
                .put("reason", missing.reason().name())
                .put("from", textOf(missing.from()))
                .put("until", textOf(missing.until()));
        return jsonMapper.writeValueAsString(message);
    }

    private static void describe(AdministrationEvent event, ObjectNode payload) {
        payload.put("operation", event.operation())
                .put("resourceType", event.resourceType())
                .put("resourcePath", event.resourcePath())
                .put("actorRealmId", event.actorRealmId());
        ArrayNode roles = payload.putArray("roles");
        event.roles().forEach(roles::add);
    }

    private ObjectNode messageWith(EventEnvelope envelope) {
        return jsonMapper.createObjectNode()
                .put("eventId", envelope.eventId().toString())
                .put("eventType", envelope.eventType())
                .put("schemaVersion", envelope.schemaVersion())
                .put("occurredAt", envelope.occurredAt().toString())
                .put("correlationId", envelope.correlationId())
                .put("actorUserId", envelope.actorUserId());
    }

    private static String textOf(Instant time) {
        return time == null ? null : time.toString();
    }
}
