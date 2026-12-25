package io.github.egeozdemirr.corebank.aml.domain.evidence;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The key of one encrypted part of a case's evidence (ADR-0034): 256 random bits as hexadecimal digits. Whoever has it
 * can read that part of the pack, and once it is destroyed nobody can. It masks itself.
 */
public final class EvidenceKey {

    private static final Pattern FORMAT = Pattern.compile("[0-9a-f]{64}");

    private final String hex;

    public EvidenceKey(String hex) {
        this.hex = Objects.requireNonNull(hex, "hex");
        if (!FORMAT.matcher(hex).matches()) {
            throw new IllegalArgumentException("an evidence key is 64 lowercase hexadecimal digits");
        }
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
