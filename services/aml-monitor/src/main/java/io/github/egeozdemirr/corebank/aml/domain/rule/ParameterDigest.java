package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/** SHA-256 of a rule version's canonical parameters, as rules.lock and the rule_version table keep it. */
public record ParameterDigest(String hex) {

    private static final Pattern FORMAT = Pattern.compile("[0-9a-f]{64}");
    private static final String ALGORITHM = "SHA-256";

    public ParameterDigest {
        Objects.requireNonNull(hex, "hex");
        if (!FORMAT.matcher(hex).matches()) {
            throw new IllegalArgumentException("a parameter digest is 64 lowercase hexadecimal digits");
        }
    }

    public static ParameterDigest of(String canonicalParameters) {
        try {
            byte[] digest = MessageDigest.getInstance(ALGORITHM)
                    .digest(canonicalParameters.getBytes(StandardCharsets.UTF_8));
            return new ParameterDigest(HexFormat.of().formatHex(digest));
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
