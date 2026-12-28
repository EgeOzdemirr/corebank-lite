package io.github.egeozdemirr.corebank.audit.infrastructure.message;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.subject.KeyUsage;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class JsonDestroyedKeyMessagesTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final JsonDestroyedKeyMessages messages = new JsonDestroyedKeyMessages(jsonMapper);

    @Test
    void theMessage_saysHowMuchTheKeyEncrypted_andUntilWhen() {
        assertThat(payload(new KeyUsage(12, Optional.of(Instant.parse("2026-12-28T10:00:00Z")))))
                .isEqualTo(jsonMapper.readTree("""
                        {"keyId":7,"records":12,"newestRecordAt":"2026-12-28T10:00:00Z"}"""));
    }

    @Test
    void aKeyThatEncryptedNothing_hasNoNewestRecord() {
        assertThat(payload(new KeyUsage(0, Optional.empty())).get("newestRecordAt").isNull()).isTrue();
    }

    private JsonNode payload(KeyUsage usage) {
        return jsonMapper.readTree(messages.messageOf(TestEvents.envelope(UUID.randomUUID()), 7, usage))
                .get("payload");
    }
}
