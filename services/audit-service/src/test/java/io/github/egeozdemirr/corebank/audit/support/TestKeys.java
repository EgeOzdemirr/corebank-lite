package io.github.egeozdemirr.corebank.audit.support;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Throwaway keys for the tests, generated per JVM, so none is ever written into the repository. Two payload keys let
 * the tests see rotation: id 2 encrypts, id 1 still decrypts.
 */
public final class TestKeys {

    private static final int KEY_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    public static final String PAYLOAD_KEYS = "2:" + newKey() + ",1:" + newKey();

    public static final String SUBJECT_INDEX_KEY = newKey();

    private TestKeys() {
    }

    /** A fresh base64 AES-256 key. */
    public static String newKey() {
        byte[] key = new byte[KEY_BYTES];
        RANDOM.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
