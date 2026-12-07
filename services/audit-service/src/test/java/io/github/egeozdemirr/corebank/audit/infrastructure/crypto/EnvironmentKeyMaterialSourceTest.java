package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Every malformed key setting stops the service at startup, and no message repeats key material. */
class EnvironmentKeyMaterialSourceTest {

    private static final String KEY = TestKeys.newKey();
    private static final String OTHER_KEY = TestKeys.newKey();
    private static final String SHORT_KEY = Base64.getEncoder().encodeToString(new byte[16]);

    @Test
    void validSetting_givesTheConfiguredKeysWithTheFirstAsPrimary() {
        KeyMaterialSource keys = CryptoFixtures.keys("7:" + KEY + ", 3:" + OTHER_KEY);

        assertThat(keys.payloadEncryptionKeys().size()).isEqualTo(2);
        assertThat(keys.payloadEncryptionKeys().getPrimary().getId()).isEqualTo(7);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void missingKeys_stopTheService(String payloadKeys) {
        assertRefused(payloadKeys, "AUDIT_PII_KEYS) is not set");
    }

    @ParameterizedTest
    @ValueSource(strings = {"KEY", "0:KEY", "-1:KEY", "one:KEY", ":KEY", "1234567890:KEY"})
    void entryWithoutAPositiveNumericId_stopsTheService(String entry) {
        assertRefused(entry.replace("KEY", KEY), "entry 1 is not id:base64");
    }

    @Test
    void emptyEntry_stopsTheService() {
        assertRefused("1:" + KEY + ",", "entry 2 is not id:base64");
    }

    @Test
    void entryWithoutKey_stopsTheService() {
        assertRefused("1:" + KEY + ",2: ", "entry 2 has no key");
    }

    @Test
    void keyThatIsNotBase64_stopsTheService() {
        assertRefused("1:" + KEY + ",2:not*base64", "entry 2 is not valid base64");
    }

    @Test
    void keyShorterThan256Bits_stopsTheService() {
        assertRefused("1:" + SHORT_KEY, "must be 32 bytes");
    }

    @Test
    void duplicateKeyId_stopsTheService() {
        assertRefused("1:" + KEY + ",1:" + OTHER_KEY, "key id 1 is used more than once");
    }

    @Test
    void properties_neverPrintTheKeys() {
        assertThat(new CryptoProperties("1:" + KEY + ",2:" + OTHER_KEY).toString()).doesNotContain(KEY, OTHER_KEY);
    }

    private static void assertRefused(String payloadKeys, String expectedMessage) {
        assertThatThrownBy(() -> CryptoFixtures.keys(payloadKeys))
                .isInstanceOf(KeyConfigurationException.class)
                .hasMessageContaining(expectedMessage)
                .hasMessageNotContaining(KEY)
                .hasMessageNotContaining(OTHER_KEY)
                .hasMessageNotContaining(SHORT_KEY);
    }
}
