package io.github.egeozdemirr.corebank.audit.infrastructure.subject;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.application.SubjectIndexBuild;
import io.github.egeozdemirr.corebank.audit.domain.subject.GenerationReason;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexDifference;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class JsonSubjectIndexMessagesTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final JsonSubjectIndexMessages messages = new JsonSubjectIndexMessages(jsonMapper);

    @Test
    void aRebuild_saysWhyAndWhatWasWrong() {
        UUID eventId = UUID.randomUUID();

        JsonNode message = jsonMapper.readTree(messages.messageOf(TestEvents.envelope(eventId),
                build(GenerationReason.REBUILD_REQUESTED, Optional.of(new IndexDifference(2, 1)))));

        assertThat(message.get("eventId").asString()).isEqualTo(eventId.toString());
        assertThat(message.get("payload")).isEqualTo(jsonMapper.readTree("""
                {"generation":3,"reason":"REBUILD_REQUESTED","rulesVersion":1,"filledUpTo":40,"unindexedRecords":5,
                 "missingBefore":2,"unfoundedBefore":1}"""));
    }

    @Test
    void withoutAComparableIndexBefore_theDifferenceIsNull_notZero() {
        JsonNode payload = jsonMapper.readTree(messages.messageOf(TestEvents.envelope(UUID.randomUUID()),
                build(GenerationReason.KEY_CHANGED, Optional.empty()))).get("payload");

        assertThat(payload.get("reason").asString()).isEqualTo("KEY_CHANGED");
        assertThat(payload.get("missingBefore").isNull()).isTrue();
        assertThat(payload.get("unfoundedBefore").isNull()).isTrue();
    }

    private static SubjectIndexBuild build(GenerationReason reason, Optional<IndexDifference> difference) {
        return new SubjectIndexBuild(new IndexGeneration(3, reason, 1, true, 1, 40, 40, false), 5, difference);
    }
}
