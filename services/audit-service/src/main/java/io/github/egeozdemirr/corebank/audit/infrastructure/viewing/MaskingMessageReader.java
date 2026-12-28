package io.github.egeozdemirr.corebank.audit.infrastructure.viewing;

import io.github.egeozdemirr.corebank.audit.application.port.MaskedMessageReader;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.viewing.PersonalDataMask;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.StoredMessages;
import io.github.egeozdemirr.corebank.crypto.FieldProtectionException;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Decrypts a v2 message bound to its event id (ADR-0014), or takes a v1 message as stored, and masks every string in
 * it by {@link PersonalDataMask}. The plaintext lives only inside {@link #maskedMessageOf}; an unreadable message is
 * logged with the record's sequence number and the error type only.
 */
@Component
class MaskingMessageReader implements MaskedMessageReader {

    private static final Logger LOG = LoggerFactory.getLogger(MaskingMessageReader.class);

    private final StoredMessages messages;
    private final JsonMapper jsonMapper;

    MaskingMessageReader(StoredMessages messages, JsonMapper jsonMapper) {
        this.messages = messages;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public Optional<String> maskedMessageOf(AuditRecord record) {
        try {
            JsonNode message = jsonMapper.readTree(messages.plaintextOf(record));
            return Optional.of(jsonMapper.writeValueAsString(masked(null, message)));
        } catch (FieldProtectionException | JacksonException unreadable) {
            LOG.warn("Audit record {} has no readable message ({})", record.sequenceNumber(),
                    unreadable.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** A masked copy; {@code fieldName} names the field (or array) holding {@code node}. */
    private JsonNode masked(String fieldName, JsonNode node) {
        return switch (node.getNodeType()) {
            case STRING -> jsonMapper.getNodeFactory().stringNode(PersonalDataMask.mask(fieldName, node.asString()));
            case OBJECT -> maskedObject(node);
            case ARRAY -> maskedArray(fieldName, node);
            default -> node;
        };
    }

    private ObjectNode maskedObject(JsonNode object) {
        ObjectNode copy = jsonMapper.createObjectNode();
        for (Map.Entry<String, JsonNode> property : object.properties()) {
            copy.set(property.getKey(), masked(property.getKey(), property.getValue()));
        }
        return copy;
    }

    /** Elements of an array are masked under the array's field name. */
    private ArrayNode maskedArray(String fieldName, JsonNode array) {
        ArrayNode copy = jsonMapper.createArrayNode();
        array.values().forEach(element -> copy.add(masked(fieldName, element)));
        return copy;
    }
}
