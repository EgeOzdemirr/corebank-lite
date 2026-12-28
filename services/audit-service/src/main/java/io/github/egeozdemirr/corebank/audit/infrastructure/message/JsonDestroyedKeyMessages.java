package io.github.egeozdemirr.corebank.audit.infrastructure.message;

import io.github.egeozdemirr.corebank.audit.application.port.DestroyedKeyMessages;
import io.github.egeozdemirr.corebank.audit.domain.subject.KeyUsage;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The message of an {@code AuditPayloadKeyDestroyed} record: the key's id, never the key, how many messages it
 * encrypted, and when the newest was recorded, which shows whether their time was up.
 */
@Component
class JsonDestroyedKeyMessages implements DestroyedKeyMessages {

    private final JsonMapper jsonMapper;

    JsonDestroyedKeyMessages(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String messageOf(EventEnvelope envelope, int keyId, KeyUsage usage) {
        ObjectNode message = RecordMessage.of(jsonMapper, envelope);
        message.putObject("payload")
                .put("keyId", keyId)
                .put("records", usage.records())
                .put("newestRecordAt", usage.newestRecordAt().map(Object::toString).orElse(null));
        return jsonMapper.writeValueAsString(message);
    }
}
