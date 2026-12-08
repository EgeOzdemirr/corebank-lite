package io.github.egeozdemirr.corebank.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class KeyedHashTest {

    private static final String HASH_KEY = TestKeys.newKey();
    /** Synthetic and algorithm-valid. */
    private static final String TCKN = "10000000146";
    private static final String OTHER_TCKN = "10000000078";

    private final KeyedHash hash = TestKeys.hash(HASH_KEY);

    @Test
    void sameValue_alwaysGivesTheSameFullLengthTag() {
        assertThat(hash.of(TCKN)).hasSize(KeyedHash.LENGTH_BYTES).isEqualTo(hash.of(TCKN))
                .isEqualTo(TestKeys.hash(HASH_KEY).of(TCKN));
    }

    @Test
    void hexTag_isTheSameTagInLowerCaseHexadecimal() {
        assertThat(hash.hexOf(TCKN)).hasSize(KeyedHash.LENGTH_BYTES * 2).isHexadecimal()
                .isEqualTo(HexFormat.of().formatHex(hash.of(TCKN)));
    }

    @Test
    void differentValues_giveDifferentTags() {
        assertThat(hash.of(OTHER_TCKN)).isNotEqualTo(hash.of(TCKN));
    }

    @Test
    void anotherKey_givesAnotherTag() {
        assertThat(TestKeys.hash(TestKeys.newKey()).of(TCKN)).isNotEqualTo(hash.of(TCKN));
    }

    /** An unkeyed hash of a TCKN can be reversed by trying all of them; the tag must not be one. */
    @Test
    void tag_isNotThePlainSha256OfTheValue() throws NoSuchAlgorithmException {
        byte[] plainHash = MessageDigest.getInstance("SHA-256").digest(TCKN.getBytes(StandardCharsets.UTF_8));

        assertThat(hash.of(TCKN)).isNotEqualTo(plainHash);
    }

    @Test
    void encryptionKeyset_cannotComputeAHash() {
        assertThatThrownBy(() -> KeyedHash.fromKeyset(
                EnvironmentKeysets.encryptionKeys(new KeySetting("encryption keys", "1:" + HASH_KEY)),
                "encryption keys"))
                .isInstanceOf(KeyConfigurationException.class)
                .hasMessage("encryption keys cannot compute a hash");
    }
}
