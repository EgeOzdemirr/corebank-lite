package io.github.egeozdemirr.corebank.aml.domain.evidence;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/** SHA-256 of a file of an evidence pack, as sha256sum prints it. */
public record Sha256Digest(String hex) {

    private static final Pattern FORMAT = Pattern.compile("[0-9a-f]{64}");
    private static final String ALGORITHM = "SHA-256";

    public Sha256Digest {
        Objects.requireNonNull(hex, "hex");
        if (!FORMAT.matcher(hex).matches()) {
            throw new IllegalArgumentException("a SHA-256 digest is 64 lowercase hexadecimal digits");
        }
    }

    public static Sha256Digest of(byte[] content) {
        try {
            return new Sha256Digest(HexFormat.of().formatHex(MessageDigest.getInstance(ALGORITHM).digest(content)));
        } catch (NoSuchAlgorithmException missing) {
            // Every Java platform has SHA-256 (java.security.MessageDigest's required algorithms).
            throw new IllegalStateException(ALGORITHM + " is missing", missing);
        }
    }

    @Override
    public String toString() {
        return hex;
    }
}
