package io.github.egeozdemirr.corebank.aml.domain.alert;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/**
 * A UUID named by a text (RFC 9562 version 8, from the text's SHA-256): the same text gives the same id on every run
 * and instance, so a match detected twice, after a restart or on reprocessing, is one alert.
 */
public final class NameBasedUuid {

    private static final String ALGORITHM = "SHA-256";
    private static final long VERSION_MASK = 0xFFFF_FFFF_FFFF_0FFFL;
    private static final long VERSION_8 = 0x0000_0000_0000_8000L;
    private static final long VARIANT_MASK = 0x3FFF_FFFF_FFFF_FFFFL;
    private static final long VARIANT_RFC_9562 = 0x8000_0000_0000_0000L;

    private NameBasedUuid() {
    }

    public static UUID of(String name) {
        ByteBuffer digest = ByteBuffer.wrap(sha256(name));
        long mostSignificant = digest.getLong() & VERSION_MASK | VERSION_8;
        long leastSignificant = digest.getLong() & VARIANT_MASK | VARIANT_RFC_9562;
        return new UUID(mostSignificant, leastSignificant);
    }

    private static byte[] sha256(String name) {
        try {
            return MessageDigest.getInstance(ALGORITHM).digest(name.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException missing) {
            // Every Java platform has SHA-256 (java.security.MessageDigest's required algorithms).
            throw new IllegalStateException(ALGORITHM + " is missing", missing);
        }
    }
}
