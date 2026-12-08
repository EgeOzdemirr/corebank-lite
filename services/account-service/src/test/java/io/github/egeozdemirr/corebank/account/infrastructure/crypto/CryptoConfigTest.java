package io.github.egeozdemirr.corebank.account.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestKeys;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyConfigurationException;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;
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
                .hasMessageContaining("ACCOUNT_PII_KEYS) is not set"));
    }

    @Test
    void withAShortIndexKey_theContextDoesNotStart() {
        context.withPropertyValues("corebank.crypto.field-keys=1:" + TestKeys.newKey(),
                        "corebank.crypto.tckn-index-key=c2hvcnQ=")
                .run(started -> assertThat(started).hasFailed()
                        .getFailure().rootCause().isInstanceOf(KeyConfigurationException.class)
                        .hasMessageContaining("ACCOUNT_TCKN_INDEX_KEY) must be 32 bytes"));
    }

    @Test
    void withValidKeys_theCipherAndTheIndexWork() {
        context.withPropertyValues("corebank.crypto.field-keys=" + TestKeys.FIELD_KEYS,
                        "corebank.crypto.tckn-index-key=" + TestKeys.TCKN_INDEX_KEY)
                .run(started -> {
                    UUID row = UUID.randomUUID();
                    String holderName = SyntheticData.fullName();
                    FieldCipher cipher = started.getBean(FieldCipher.class);
                    byte[] ciphertext = cipher.encrypt(holderName, ProtectedColumn.ACCOUNT_HOLDER_NAME, row);
                    assertThat(cipher.decrypt(ciphertext, ProtectedColumn.ACCOUNT_HOLDER_NAME, row))
                            .isEqualTo(holderName);
                    assertThat(started.getBean(KeyedHash.class).of(SyntheticData.tckn()))
                            .hasSize(KeyedHash.LENGTH_BYTES);
                });
    }
}
