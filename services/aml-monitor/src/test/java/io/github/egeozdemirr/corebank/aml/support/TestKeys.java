package io.github.egeozdemirr.corebank.aml.support;

import java.security.SecureRandom;
import java.util.Base64;

/** Throwaway keys for the tests, generated per JVM, so no key is ever written into the repository (ADR-0030). */
public final class TestKeys {

    /** The id of the one field key, which the key id gauge reports. */
    public static final String FIELD_KEY_ID = "1";
    private static final int KEY_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();
    public static final String FIELD_KEYS = FIELD_KEY_ID + ":" + newKey();
    public static final String IBAN_INDEX_KEY = newKey();

    private TestKeys() {
    }

    /** A fresh base64 AES-256 / HMAC-SHA256 key. */
    public static String newKey() {
        byte[] key = new byte[KEY_BYTES];
        RANDOM.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
