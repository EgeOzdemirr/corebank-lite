package io.github.egeozdemirr.corebank.account.infrastructure.crypto;

import io.github.egeozdemirr.corebank.account.support.TestKeys;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;

/** Ciphers and indexes built the way {@link CryptoConfig} builds them, from keys chosen by the test. */
public final class CryptoFixtures {

    private CryptoFixtures() {
    }

    public static FieldCipher cipher(String fieldKeys) {
        return new CryptoConfig().fieldCipher(keys(fieldKeys, TestKeys.newKey()));
    }

    public static KeyedHash index(String indexKey) {
        return new CryptoConfig().tcknBlindIndex(keys("1:" + TestKeys.newKey(), indexKey));
    }

    public static KeyMaterialSource keys(String fieldKeys, String indexKey) {
        return new EnvironmentKeyMaterialSource(new CryptoProperties(fieldKeys, indexKey));
    }
}
