package io.github.egeozdemirr.corebank.aml.domain.evidence;

import java.util.Objects;
import java.util.regex.Pattern;

/** SHA-256 of a file of an evidence pack, as sha256sum prints it. */
public record Sha256Digest(String hex) {

    private static final Pattern FORMAT = Pattern.compile("[0-9a-f]{64}");

    public Sha256Digest {
        Objects.requireNonNull(hex, "hex");
        if (!FORMAT.matcher(hex).matches()) {
            throw new IllegalArgumentException("a SHA-256 digest is 64 lowercase hexadecimal digits");
        }
    }

    @Override
    public String toString() {
        return hex;
    }
}
