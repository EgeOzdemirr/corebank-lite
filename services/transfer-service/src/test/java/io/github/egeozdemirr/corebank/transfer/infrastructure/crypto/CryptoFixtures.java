package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;
import io.github.egeozdemirr.corebank.transfer.support.TestKeys;

/** Ciphers and keyed hashes built the way {@link CryptoConfig} builds them, from keys chosen by the test. */
public final class CryptoFixtures {

    private CryptoFixtures() {
    }

    public static FieldCipher cipher(String fieldKeys) {
        return new CryptoConfig().fieldCipher(keys(fieldKeys, TestKeys.newKey()));
    }

    public static KeyedHash hash(String hmacKey) {
        return new CryptoConfig().idempotencyHash(keys("1:" + TestKeys.newKey(), hmacKey));
    }

    public static KeyMaterialSource keys(String fieldKeys, String hmacKey) {
        return new EnvironmentKeyMaterialSource(new CryptoProperties(fieldKeys, hmacKey));
    }
}
