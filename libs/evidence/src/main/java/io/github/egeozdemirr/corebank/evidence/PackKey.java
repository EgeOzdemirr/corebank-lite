package io.github.egeozdemirr.corebank.evidence;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The key of one encrypted file of one pack (ADR-0034): 256 random bits as hexadecimal digits. Whoever has it can read
 * that file, and once it is destroyed nobody can. It masks itself.
 */
public final class PackKey {

    private static final int BYTES = 32;
    private static final Pattern FORMAT = Pattern.compile("[0-9a-f]{64}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String hex;

    public PackKey(String hex) {
        this.hex = Objects.requireNonNull(hex, "hex");
        if (!FORMAT.matcher(hex).matches()) {
            throw new IllegalArgumentException("a pack's key is 64 lowercase hexadecimal digits");
        }
    }

    public static PackKey random() {
        byte[] bits = new byte[BYTES];
        RANDOM.nextBytes(bits);
        return new PackKey(HexFormat.of().formatHex(bits));
    }

    /** The key itself, for encryption and for a recorded opening only. */
    public String hex() {
        return hex;
    }

    @Override
    public String toString() {
        return "PackKey[hidden]";
    }
}
