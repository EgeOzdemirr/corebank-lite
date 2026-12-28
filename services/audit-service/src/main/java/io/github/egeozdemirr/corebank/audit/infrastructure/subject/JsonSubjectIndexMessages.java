package io.github.egeozdemirr.corebank.audit.infrastructure.subject;

import io.github.egeozdemirr.corebank.audit.application.SubjectIndexBuild;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndexMessages;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexDifference;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.infrastructure.message.RecordMessage;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The message of an {@code AuditSubjectIndexBuilt} record. It names no subject and no record. */
@Component
class JsonSubjectIndexMessages implements SubjectIndexMessages {

    private final JsonMapper jsonMapper;

    JsonSubjectIndexMessages(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String messageOf(EventEnvelope envelope, SubjectIndexBuild build) {
        IndexGeneration generation = build.generation();
        ObjectNode message = RecordMessage.of(jsonMapper, envelope);
        message.putObject("payload")
                .put("generation", generation.number())
                .put("reason", generation.reason().name())
                .put("rulesVersion", generation.rulesVersion())
                .put("filledUpTo", generation.filledUpTo())
                .put("unindexedRecords", build.unindexedRecords())
                .put("missingBefore", build.difference().map(IndexDifference::missingBefore).orElse(null))
                .put("unfoundedBefore", build.difference().map(IndexDifference::unfoundedBefore).orElse(null));
        return jsonMapper.writeValueAsString(message);
    }
}
