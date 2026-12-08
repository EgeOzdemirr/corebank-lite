package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyConfigurationException;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;
import io.github.egeozdemirr.corebank.transfer.support.TestKeys;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The keys are checked while the context starts, so a service with bad keys never accepts a request. */
class CryptoConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(CryptoConfig.class);

    @Test
    void withoutKeys_theContextDoesNotStart() {
        context.run(started -> assertThat(started).hasFailed()
                .getFailure().rootCause().isInstanceOf(KeyConfigurationException.class)
                .hasMessageContaining("TRANSFER_PII_KEYS) is not set"));
    }

    @Test
    void withAShortHmacKey_theContextDoesNotStart() {
        context.withPropertyValues("corebank.crypto.field-keys=1:" + TestKeys.newKey(),
                        "corebank.crypto.idempotency-hmac-key=c2hvcnQ=")
                .run(started -> assertThat(started).hasFailed()
                        .getFailure().rootCause().isInstanceOf(KeyConfigurationException.class)
                        .hasMessageContaining("TRANSFER_IDEMPOTENCY_HMAC_KEY) must be 32 bytes"));
    }

    @Test
    void withValidKeys_theCipherAndTheHashWork() {
        context.withPropertyValues("corebank.crypto.field-keys=" + TestKeys.FIELD_KEYS,
                        "corebank.crypto.idempotency-hmac-key=" + TestKeys.IDEMPOTENCY_HMAC_KEY)
                .run(started -> {
                    UUID row = UUID.randomUUID();
                    FieldCipher cipher = started.getBean(FieldCipher.class);
                    byte[] ciphertext = cipher.encrypt(TestTransfers.TARGET_IBAN,
                            ProtectedColumn.TRANSFER_TARGET_IBAN, row);
                    assertThat(cipher.decrypt(ciphertext, ProtectedColumn.TRANSFER_TARGET_IBAN, row))
                            .isEqualTo(TestTransfers.TARGET_IBAN);
                    assertThat(started.getBean(KeyedHash.class).hexOf(TestTransfers.TARGET_IBAN))
                            .hasSize(KeyedHash.LENGTH_BYTES * 2);
                });
    }
}
