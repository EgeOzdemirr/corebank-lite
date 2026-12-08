package io.github.egeozdemirr.corebank.crypto;

import java.security.SecureRandom;
import java.util.Base64;

/** Throwaway keys for the tests, generated per JVM, so no key is ever written into the repository. */
final class TestKeys {

    private static final int KEY_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private TestKeys() {
    }

    /** A fresh base64 AES-256 / HMAC-SHA256 key. */
    static String newKey() {
        byte[] key = new byte[KEY_BYTES];
        RANDOM.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    static FieldCipher cipher(String keyList) {
        return FieldCipher.fromKeyset(EnvironmentKeysets.encryptionKeys(new KeySetting("test keys", keyList)),
                "test keys");
    }

    static KeyedHash hash(String key) {
        KeySetting encryption = new KeySetting("test encryption keys", "1:" + newKey());
        return KeyedHash.fromKeyset(EnvironmentKeysets.encryptionAndHashKeys(encryption,
                new KeySetting("test hash key", key)).hashKey(), "test hash key");
    }
}
