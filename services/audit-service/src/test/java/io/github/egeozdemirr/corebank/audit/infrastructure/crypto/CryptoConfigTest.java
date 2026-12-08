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

    @Test
    void withoutKeys_theContextDoesNotStart() {
        context.run(started -> assertThat(started).hasFailed()
                .getFailure().rootCause().isInstanceOf(KeyConfigurationException.class)
                .hasMessageContaining("AUDIT_PII_KEYS) is not set"));
    }

    @Test
    void withAShortKey_theContextDoesNotStart() {
        context.withPropertyValues("corebank.crypto.payload-keys=1:c2hvcnQ=")
                .run(started -> assertThat(started).hasFailed()
                        .getFailure().rootCause().isInstanceOf(KeyConfigurationException.class)
                        .hasMessageContaining("AUDIT_PII_KEYS) entry 1 must be 32 bytes"));
    }

    @Test
    void withValidKeys_theEncryptorWorks() {
        context.withPropertyValues("corebank.crypto.payload-keys=" + TestKeys.PAYLOAD_KEYS)
                .run(started -> {
                    UUID eventId = UUID.randomUUID();
                    EncryptedPayload payload = started.getBean(PayloadEncryptor.class).encrypt(eventId, "{}");
                    assertThat(started.getBean(FieldCipher.class)
                            .decrypt(payload.ciphertext(), ProtectedColumn.AUDIT_RECORD_PAYLOAD, eventId))
                            .isEqualTo("{}");
                });
    }
}
