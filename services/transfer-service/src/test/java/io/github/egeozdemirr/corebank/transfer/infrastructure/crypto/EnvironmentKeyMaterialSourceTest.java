package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.crypto.KeyConfigurationException;
import io.github.egeozdemirr.corebank.transfer.support.TestKeys;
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
    void validSettings_giveTheConfiguredKeysWithTheFirstAsPrimary() {
        KeyMaterialSource keys = CryptoFixtures.keys("7:" + KEY + ", 3:" + OTHER_KEY, TestKeys.newKey());

        assertThat(keys.fieldEncryptionKeys().size()).isEqualTo(2);
        assertThat(keys.fieldEncryptionKeys().getPrimary().getId()).isEqualTo(7);
        assertThat(keys.idempotencyHmacKey().size()).isEqualTo(1);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void missingFieldKeys_stopTheService(String fieldKeys) {
        assertRefused(fieldKeys, KEY, "TRANSFER_PII_KEYS");
    }

    @ParameterizedTest
    @NullAndEmptySource
    void missingHmacKey_stopsTheService(String hmacKey) {
        assertRefused("1:" + KEY, hmacKey, "TRANSFER_IDEMPOTENCY_HMAC_KEY");
    }

    @Test
    void keyShorterThan256Bits_stopsTheService() {
        assertRefused("1:" + SHORT_KEY, OTHER_KEY, "must be 32 bytes");
        assertRefused("1:" + KEY, SHORT_KEY, "TRANSFER_IDEMPOTENCY_HMAC_KEY) must be 32 bytes");
    }

    @Test
    void hmacKeyThatIsAlsoAnEncryptionKey_stopsTheService() {
        assertRefused("1:" + OTHER_KEY + ",2:" + KEY, KEY, "must differ from every key");
    }

    @Test
    void properties_neverPrintTheKeys() {
        assertThat(new CryptoProperties("1:" + KEY, OTHER_KEY).toString()).doesNotContain(KEY, OTHER_KEY);
    }

    private static void assertRefused(String fieldKeys, String hmacKey, String expectedMessage) {
        assertThatThrownBy(() -> CryptoFixtures.keys(fieldKeys, hmacKey))
                .isInstanceOf(KeyConfigurationException.class)
                .hasMessageContaining(expectedMessage)
                .hasMessageNotContaining(KEY)
                .hasMessageNotContaining(OTHER_KEY)
                .hasMessageNotContaining(SHORT_KEY);
    }
}
