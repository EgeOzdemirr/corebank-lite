package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.PlaintextPayload;
import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class KeysetPayloadKeysTest {

    private final KeysetPayloadKeys keys = new KeysetPayloadKeys(CryptoFixtures.keys("2:" + TestKeys.newKey()));

    @Test
    void aMessageOfAKeyTheServiceLacks_namesIt() {
        assertThat(keys.missingFor(encryptedWith(1))).hasValue(1);
        assertThat(keys.missingFor(encryptedWith(2))).as("the id is what counts here").isEmpty();
        assertThat(keys.has(2)).isTrue();
        assertThat(keys.has(1)).isFalse();
    }

    @Test
    void whatNeedsNoKey_missesNone() {
        assertThat(keys.missingFor(new PlaintextPayload("{}"))).isEmpty();
        assertThat(keys.missingFor(new EncryptedPayload(new byte[] {9}))).isEmpty();
    }

    private static EncryptedPayload encryptedWith(int keyId) {
        return new FieldCipherPayloadEncryptor(CryptoFixtures.cipher(keyId + ":" + TestKeys.newKey()))
                .encrypt(UUID.randomUUID(), "{}");
    }
}
