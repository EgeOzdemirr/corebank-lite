package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import io.github.egeozdemirr.corebank.crypto.KeyConfigurationException;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * This service's key settings: each problem names the setting it is in, and no message repeats key material. The
 * crypto library's own tests cover every way a key list can be malformed.
 */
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

    @Test
    void keyShorterThan256Bits_stopsTheService() {
        assertRefused("1:" + SHORT_KEY, "AUDIT_PII_KEYS) entry 1 must be 32 bytes");
    }

    /** One key for both purposes would tie the index to the messages. */
    @Test
    void indexKeyThatIsAlsoAPayloadKey_stopsTheService() {
        CryptoProperties sameKeyTwice = new CryptoProperties("1:" + KEY, KEY);

        assertThatThrownBy(() -> new EnvironmentKeyMaterialSource(sameKeyTwice))
                .isInstanceOf(KeyConfigurationException.class)
                .hasMessageContaining("AUDIT_SUBJECT_INDEX_KEY) must differ")
                .hasMessageNotContaining(KEY);
    }

    @Test
    void properties_neverPrintTheKeys() {
        assertThat(new CryptoProperties("1:" + KEY, OTHER_KEY).toString()).doesNotContain(KEY, OTHER_KEY);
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
