package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;

/** Ciphers built the way {@link CryptoConfig} builds them, from keys chosen by the test. */
public final class CryptoFixtures {

    private CryptoFixtures() {
    }

    public static FieldCipher cipher(String payloadKeys) {
        return new CryptoConfig().fieldCipher(keys(payloadKeys));
    }

    public static KeyMaterialSource keys(String payloadKeys) {
        return new EnvironmentKeyMaterialSource(new CryptoProperties(payloadKeys));
    }
}
