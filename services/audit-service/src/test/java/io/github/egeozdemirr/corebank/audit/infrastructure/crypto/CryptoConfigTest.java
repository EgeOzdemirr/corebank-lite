package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.application.port.PayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyConfigurationException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The keys are checked while the context starts, so a service with bad keys never records an event. */
class CryptoConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(CryptoConfig.class, FieldCipherPayloadEncryptor.class);

    private static final String INDEX_KEY = "corebank.crypto.subject-index-key=" + TestKeys.SUBJECT_INDEX_KEY;

    @Test
    void withoutKeys_theContextDoesNotStart() {
        context.run(started -> assertThat(started).hasFailed()
                .getFailure().rootCause().isInstanceOf(KeyConfigurationException.class)
                .hasMessageContaining("AUDIT_PII_KEYS) is not set"));
    }

    @Test
    void withAShortKey_theContextDoesNotStart() {
        context.withPropertyValues("corebank.crypto.payload-keys=1:c2hvcnQ=", INDEX_KEY)
                .run(started -> assertThat(started).hasFailed()
                        .getFailure().rootCause().isInstanceOf(KeyConfigurationException.class)
                        .hasMessageContaining("AUDIT_PII_KEYS) entry 1 must be 32 bytes"));
    }

    /** Without it nothing could be found by subject, and nobody would notice (ADR-0039). */
    @Test
    void withoutTheSubjectIndexKey_theContextDoesNotStart() {
        context.withPropertyValues("corebank.crypto.payload-keys=" + TestKeys.PAYLOAD_KEYS)
                .run(started -> assertThat(started).hasFailed()
                        .getFailure().rootCause().isInstanceOf(KeyConfigurationException.class)
                        .hasMessageContaining("AUDIT_SUBJECT_INDEX_KEY) is not set"));
    }

    @Test
    void withValidKeys_theEncryptorWorks() {
        context.withPropertyValues("corebank.crypto.payload-keys=" + TestKeys.PAYLOAD_KEYS, INDEX_KEY)
                .run(started -> {
                    UUID eventId = UUID.randomUUID();
                    EncryptedPayload payload = started.getBean(PayloadEncryptor.class).encrypt(eventId, "{}");
                    assertThat(started.getBean(FieldCipher.class)
                            .decrypt(payload.ciphertext(), ProtectedColumn.AUDIT_RECORD_PAYLOAD, eventId))
                            .isEqualTo("{}");
                });
    }
}
