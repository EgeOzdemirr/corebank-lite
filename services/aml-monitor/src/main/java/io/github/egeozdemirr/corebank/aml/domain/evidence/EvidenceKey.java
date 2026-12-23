package io.github.egeozdemirr.corebank.aml.domain.evidence;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The key of one case's encrypted evidence (ADR-0034): 256 random bits as hexadecimal digits. Whoever has it can read
 * the notes and parties in the pack, and once it is destroyed nobody can. It masks itself.
 */
public final class EvidenceKey {

    private static final int BYTES = 32;
    private static final Pattern FORMAT = Pattern.compile("[0-9a-f]{64}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String hex;

    public EvidenceKey(String hex) {
        this.hex = Objects.requireNonNull(hex, "hex");
        if (!FORMAT.matcher(hex).matches()) {
            throw new IllegalArgumentException("an evidence key is 64 lowercase hexadecimal digits");
        }
    }

    public static EvidenceKey random() {
        byte[] bits = new byte[BYTES];
        RANDOM.nextBytes(bits);
        return new EvidenceKey(HexFormat.of().formatHex(bits));
    }

    /** The key itself, for encryption and for a recorded opening only. */
    public String hex() {
        return hex;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof EvidenceKey key && hex.equals(key.hex);
    }

    @Override
    public int hashCode() {
        return hex.hashCode();
    }

    @Override
    public String toString() {
        return "EvidenceKey[hidden]";
    }
}
