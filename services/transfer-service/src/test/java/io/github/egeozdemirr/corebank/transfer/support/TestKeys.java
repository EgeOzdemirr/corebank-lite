package io.github.egeozdemirr.corebank.transfer.support;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Throwaway keys and passwords for the tests, generated per JVM, so none is ever written into the repository. Two
 * field encryption keys let the tests see rotation: id 2 encrypts, id 1 still decrypts.
 */
public final class TestKeys {

    private static final int KEY_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    public static final String FIELD_KEYS = "2:" + newKey() + ",1:" + newKey();
    public static final String IDEMPOTENCY_HMAC_KEY = newKey();
    /** transfer-service's Redis ACL user (infra/redis/start-redis.sh). */
    public static final String REDIS_USERNAME = "transfer-service";
    public static final String REDIS_PASSWORD = newKey();
    /** The optional read-only Redis user; the tests inspect keys and expiry times with it. */
    public static final String REDIS_INSPECTOR_USERNAME = "inspector";
    public static final String REDIS_INSPECTOR_PASSWORD = newKey();
    /** The gateway's Redis user; start-redis.sh requires it, transfer-service never logs in with it. */
    public static final String REDIS_GATEWAY_USERNAME = "gateway";
    public static final String REDIS_GATEWAY_PASSWORD = newKey();

    private TestKeys() {
    }

    /** A fresh base64 AES-256 / HMAC-SHA256 key, also usable as a password. */
    public static String newKey() {
        byte[] key = new byte[KEY_BYTES];
        RANDOM.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
