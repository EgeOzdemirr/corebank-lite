package io.github.egeozdemirr.corebank.audit.domain.trail;

import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/** A SHA-256 hash of the audit chain, as 64 lowercase hexadecimal characters (ADR-0011). */
public record ChainHash(String hex) {

    /** Bytes of a SHA-256 digest. */
    public static final int LENGTH_IN_BYTES = 32;

    private static final int HEX_DIGITS_PER_BYTE = 2;
    private static final int LENGTH_IN_HEX_DIGITS = LENGTH_IN_BYTES * HEX_DIGITS_PER_BYTE;

    private static final Pattern LOWERCASE_HEX = Pattern.compile("[0-9a-f]{" + LENGTH_IN_HEX_DIGITS + "}");
    private static final HexFormat HEX = HexFormat.of();

    /** The "previous hash" of the first record: there is nothing before it. */
    public static final ChainHash GENESIS = new ChainHash("0".repeat(LENGTH_IN_HEX_DIGITS));

    public ChainHash {
        Objects.requireNonNull(hex, "hex");
        if (!LOWERCASE_HEX.matcher(hex).matches()) {
            throw new IllegalArgumentException("A chain hash has " + LENGTH_IN_HEX_DIGITS + " lowercase hex digits");
        }
    }

    public static ChainHash of(byte[] digest) {
        if (digest.length != LENGTH_IN_BYTES) {
            throw new IllegalArgumentException("A chain hash has " + LENGTH_IN_BYTES + " bytes");
        }
        return new ChainHash(HEX.formatHex(digest));
    }

    @Override
    public String toString() {
        return hex;
    }
}
