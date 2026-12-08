package io.github.egeozdemirr.corebank.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.crypto.tink.KeysetHandle;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Every malformed key setting stops the service at startup, and no message repeats key material. */
class EnvironmentKeysetsTest {

    private static final String ENCRYPTION_KEYS = "corebank.crypto.field-keys (TEST_PII_KEYS)";
    private static final String HASH_KEY = "corebank.crypto.hash-key (TEST_HASH_KEY)";
    private static final String KEY = TestKeys.newKey();
    private static final String OTHER_KEY = TestKeys.newKey();
    private static final String SHORT_KEY = Base64.getEncoder().encodeToString(new byte[16]);

    @Test
    void validList_givesTheConfiguredKeysWithTheFirstAsPrimary() {
        KeysetHandle keys = encryptionKeys("7:" + KEY + ", 3:" + OTHER_KEY);

        assertThat(keys.size()).isEqualTo(2);
        assertThat(keys.getPrimary().getId()).isEqualTo(7);
    }

    @Test
    void validPair_givesBothKeysets() {
        EnvironmentKeysets.EncryptionAndHashKeys keys = pair("1:" + KEY, OTHER_KEY);

        assertThat(keys.encryptionKeys().size()).isEqualTo(1);
        assertThat(keys.hashKey().size()).isEqualTo(1);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void missingList_stopsTheService(String keyList) {
        assertRefused(() -> encryptionKeys(keyList), ENCRYPTION_KEYS + " is not set");
        assertRefused(() -> pair(keyList, KEY), ENCRYPTION_KEYS + " is not set");
    }

    @ParameterizedTest
    @NullAndEmptySource
    void missingHashKey_stopsTheService(String hashKey) {
        assertRefused(() -> pair("1:" + KEY, hashKey), HASH_KEY + " is not set");
    }

    @ParameterizedTest
    @ValueSource(strings = {"KEY", "0:KEY", "-1:KEY", "one:KEY", ":KEY", "1234567890:KEY"})
    void entryWithoutAPositiveNumericId_stopsTheService(String entry) {
        assertRefused(() -> encryptionKeys(entry.replace("KEY", KEY)), "entry 1 is not id:base64");
    }

    @Test
    void emptyEntryOrEntryWithoutAKey_stopsTheService() {
        assertRefused(() -> encryptionKeys("1:" + KEY + ","), "entry 2 is not id:base64");
        assertRefused(() -> encryptionKeys("1:" + KEY + ",2:"), "entry 2 is not set");
    }

    @Test
    void keyThatIsNotBase64_stopsTheService() {
        assertRefused(() -> encryptionKeys("1:" + KEY + ",2:not*base64"), "entry 2 is not valid base64");
    }

    @Test
    void keyShorterThan256Bits_stopsTheService() {
        assertRefused(() -> encryptionKeys("1:" + SHORT_KEY), "must be 32 bytes");
        assertRefused(() -> pair("1:" + KEY, SHORT_KEY), HASH_KEY + " must be 32 bytes");
    }

    @Test
    void duplicateKeyId_stopsTheService() {
        assertRefused(() -> encryptionKeys("1:" + KEY + ",1:" + OTHER_KEY), "key id 1 is used more than once");
    }

    @Test
    void hashKeyThatIsAlsoAnEncryptionKey_stopsTheService() {
        assertRefused(() -> pair("1:" + OTHER_KEY + ",2:" + KEY, KEY),
                HASH_KEY + " must differ from every key of " + ENCRYPTION_KEYS);
    }

    @Test
    void setting_neverPrintsItsValue() {
        assertThat(new KeySetting(ENCRYPTION_KEYS, "1:" + KEY).toString())
                .contains(ENCRYPTION_KEYS).doesNotContain(KEY);
    }

    private static KeysetHandle encryptionKeys(String keyList) {
        return EnvironmentKeysets.encryptionKeys(new KeySetting(ENCRYPTION_KEYS, keyList));
    }

    private static EnvironmentKeysets.EncryptionAndHashKeys pair(String keyList, String hashKey) {
        return EnvironmentKeysets.encryptionAndHashKeys(new KeySetting(ENCRYPTION_KEYS, keyList),
                new KeySetting(HASH_KEY, hashKey));
    }

    private static void assertRefused(Runnable loading, String expectedMessage) {
        assertThatThrownBy(loading::run)
                .isInstanceOf(KeyConfigurationException.class)
                .hasMessageContaining(expectedMessage)
                .hasMessageNotContaining(KEY)
                .hasMessageNotContaining(OTHER_KEY)
                .hasMessageNotContaining(SHORT_KEY);
    }
}
