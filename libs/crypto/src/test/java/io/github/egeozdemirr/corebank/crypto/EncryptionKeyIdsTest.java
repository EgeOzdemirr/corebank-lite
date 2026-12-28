package io.github.egeozdemirr.corebank.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EncryptionKeyIdsTest {

    private static final int LARGEST_KEY_ID = 999_999_999;

    @Test
    void aCiphertext_namesTheKeyThatEncryptedIt() {
        byte[] ciphertext = encryptedWith(LARGEST_KEY_ID);

        assertThat(EncryptionKeyIds.neededBy(ciphertext)).hasValue(LARGEST_KEY_ID);
        assertThat(ciphertext).startsWith(EncryptionKeyIds.prefixOf(LARGEST_KEY_ID));
    }

    @Test
    void whatIsNoCiphertext_namesNoKey() {
        assertThat(EncryptionKeyIds.neededBy(new byte[0])).isEmpty();
        assertThat(EncryptionKeyIds.neededBy(EncryptionKeyIds.prefixOf(1))).as("nothing behind the id").isEmpty();
        assertThat(EncryptionKeyIds.neededBy("plain text".getBytes(StandardCharsets.UTF_8))).isEmpty();
    }

    @Test
    void theIdsOfAKeyset_areThoseOfItsList() {
        EncryptionKeyIds ids = EncryptionKeyIds.of(EnvironmentKeysets.encryptionKeys(
                new KeySetting("test keys", "7:" + TestKeys.newKey() + ",3:" + TestKeys.newKey())));

        assertThat(ids.contains(7)).isTrue();
        assertThat(ids.contains(3)).isTrue();
        assertThat(ids.contains(1)).isFalse();
    }

    private static byte[] encryptedWith(int keyId) {
        return TestKeys.cipher(keyId + ":" + TestKeys.newKey())
                .encrypt("Synthetic", TestColumn.HOLDER_NAME, UUID.randomUUID());
    }
}
