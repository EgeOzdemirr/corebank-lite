package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.support.TestKeys;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class KeyedHashTest {

    private static final String HMAC_KEY = TestKeys.newKey();
    private static final String VALUE = TestTransfers.TARGET_IBAN;

    private final KeyedHash hash = CryptoFixtures.hash(HMAC_KEY);

    @Test
    void sameValue_alwaysGivesTheSameFullLengthHexTag() {
        assertThat(hash.hexOf(VALUE)).hasSize(KeyedHash.LENGTH_BYTES * 2).isHexadecimal()
                .isEqualTo(hash.hexOf(VALUE)).isEqualTo(CryptoFixtures.hash(HMAC_KEY).hexOf(VALUE));
    }

    @Test
    void differentValues_giveDifferentTags() {
        assertThat(hash.hexOf(TestTransfers.SOURCE_IBAN)).isNotEqualTo(hash.hexOf(VALUE));
    }

    @Test
    void anotherKey_givesAnotherTag() {
        assertThat(CryptoFixtures.hash(TestKeys.newKey()).hexOf(VALUE)).isNotEqualTo(hash.hexOf(VALUE));
    }

    /** An unkeyed hash of a request can be matched by trying candidate IBANs and amounts; the tag must not be one. */
    @Test
    void tag_isNotThePlainSha256OfTheValue() throws NoSuchAlgorithmException {
        byte[] plainHash = MessageDigest.getInstance("SHA-256").digest(VALUE.getBytes(StandardCharsets.UTF_8));

        assertThat(hash.hexOf(VALUE)).isNotEqualTo(HexFormat.of().formatHex(plainHash));
    }
}
