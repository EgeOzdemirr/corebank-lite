package io.github.egeozdemirr.corebank.audit.infrastructure.subject;

import io.github.egeozdemirr.corebank.audit.application.port.SubjectReader;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.audit.domain.subject.UnindexedReason;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.StoredMessages;
import io.github.egeozdemirr.corebank.crypto.FieldProtectionException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads the ids a message's {@link SubjectRules} name. Nothing else of the message is looked at or kept. */
@Component
class JsonSubjectReader implements SubjectReader {

    private static final String PAYLOAD = "payload";
    /** {@link UUID#fromString} takes shorter texts too and would turn them into another id. */
    private static final Pattern FULL_UUID =
            Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    private final StoredMessages messages;
    private final JsonMapper jsonMapper;

    JsonSubjectReader(StoredMessages messages, JsonMapper jsonMapper) {
        this.messages = messages;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public RecordSubjects subjectsOf(AuditedEvent event) {
        return read(event.envelope().eventType(), event.payload());
    }

    @Override
    public RecordSubjects subjectsOf(AuditRecord record) {
        try {
            return read(record.envelope().eventType(), messages.plaintextOf(record));
        } catch (FieldProtectionException undecryptable) {
            return RecordSubjects.unknown(UnindexedReason.UNREADABLE);
        }
    }

    private RecordSubjects read(String eventType, String message) {
        Optional<Map<String, SubjectType>> fields = SubjectRules.fieldsOf(eventType);
        if (fields.isEmpty()) {
            return RecordSubjects.unknown(UnindexedReason.UNKNOWN_EVENT_TYPE);
        }
        try {
            return read(fields.get(), jsonMapper.readTree(message).path(PAYLOAD));
        } catch (JacksonException unreadable) {
            return RecordSubjects.unknown(UnindexedReason.UNREADABLE);
        }
    }

    private static RecordSubjects read(Map<String, SubjectType> fields, JsonNode payload) {
        Set<Subject> subjects = new HashSet<>();
        boolean complete = true;
        for (Map.Entry<String, SubjectType> field : fields.entrySet()) {
            for (JsonNode value : valuesOf(payload.path(field.getKey()))) {
                Optional<UUID> id = idIn(value);
                id.ifPresent(found -> subjects.add(new Subject(field.getValue(), found)));
                complete = complete && id.isPresent();
            }
        }
        return new RecordSubjects(subjects,
                complete ? Optional.empty() : Optional.of(UnindexedReason.INVALID_ID));
    }

    /** One id, a list of them, or none: an event may leave a subject out or name it as null. */
    private static List<JsonNode> valuesOf(JsonNode field) {
        if (field.isMissingNode() || field.isNull()) {
            return List.of();
        }
        return field.isArray() ? List.copyOf(field.values()) : List.of(field);
    }

    private static Optional<UUID> idIn(JsonNode value) {
        return value.isString() && FULL_UUID.matcher(value.asString()).matches()
                ? Optional.of(UUID.fromString(value.asString()))
                : Optional.empty();
    }
}
