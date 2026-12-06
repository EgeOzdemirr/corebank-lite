package io.github.egeozdemirr.corebank.account.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestKeys;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.junit.jupiter.api.Test;

class BlindIndexTest {

    private static final String INDEX_KEY = TestKeys.newKey();

    private final BlindIndex index = CryptoFixtures.index(INDEX_KEY);
    private final String tckn = SyntheticData.tckn();

    @Test
    void sameTckn_alwaysGivesTheSameFullLengthIndex() {
        assertThat(index.of(tckn)).hasSize(BlindIndex.LENGTH_BYTES).isEqualTo(index.of(tckn));
        assertThat(CryptoFixtures.index(INDEX_KEY).of(tckn)).isEqualTo(index.of(tckn));
    }

    @Test
    void differentTckns_giveDifferentIndexes() {
        String otherTckn = SyntheticData.tckn();
        while (otherTckn.equals(tckn)) {
            otherTckn = SyntheticData.tckn();
        }

        assertThat(index.of(otherTckn)).isNotEqualTo(index.of(tckn));
    }

    @Test
    void anotherKey_givesAnotherIndex() {
        assertThat(CryptoFixtures.index(TestKeys.newKey()).of(tckn)).isNotEqualTo(index.of(tckn));
    }

    /** An unkeyed hash of a TCKN can be reversed by trying all of them; the index must not be one. */
    @Test
    void index_isNotThePlainSha256OfTheTckn() throws NoSuchAlgorithmException {
        byte[] plainHash = MessageDigest.getInstance("SHA-256").digest(tckn.getBytes(StandardCharsets.UTF_8));

        assertThat(index.of(tckn)).isNotEqualTo(plainHash);
    }
}
