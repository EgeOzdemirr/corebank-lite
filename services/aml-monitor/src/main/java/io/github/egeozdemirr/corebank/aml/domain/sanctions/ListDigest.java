package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/** The SHA-256 of a list file as loaded, in lower-case hex: the same file is the same version. */
public record ListDigest(String hex) {

    private static final Pattern SHA_256_HEX = Pattern.compile("[0-9a-f]{64}");

    public ListDigest {
        Objects.requireNonNull(hex, "hex");
        if (!SHA_256_HEX.matcher(hex).matches()) {
            throw new IllegalArgumentException("A list digest is 64 lower-case hex digits");
        }
    }

    public static ListDigest of(byte[] sha256) {
        return new ListDigest(HexFormat.of().formatHex(sha256));
    }

    @Override
    public String toString() {
        return hex;
    }
}
