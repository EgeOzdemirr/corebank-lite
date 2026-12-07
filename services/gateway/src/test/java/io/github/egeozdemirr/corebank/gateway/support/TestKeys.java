package io.github.egeozdemirr.corebank.gateway.support;

import java.security.SecureRandom;
import java.util.Base64;

/** Throwaway Redis passwords for the tests, generated per JVM, so none is ever written into the repository. */
public final class TestKeys {

    private static final int PASSWORD_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** The gateway's Redis ACL user (infra/redis/start-redis.sh). */
    public static final String REDIS_GATEWAY_USERNAME = "gateway";
    public static final String REDIS_GATEWAY_PASSWORD = newPassword();
    /** transfer-service's Redis user; start-redis.sh requires it, the tests use it to show the two are separated. */
    public static final String REDIS_TRANSFER_SERVICE_USERNAME = "transfer-service";
    public static final String REDIS_TRANSFER_SERVICE_PASSWORD = newPassword();

    private TestKeys() {
    }

    public static String newPassword() {
        byte[] password = new byte[PASSWORD_BYTES];
        RANDOM.nextBytes(password);
        return Base64.getEncoder().encodeToString(password);
    }
}
