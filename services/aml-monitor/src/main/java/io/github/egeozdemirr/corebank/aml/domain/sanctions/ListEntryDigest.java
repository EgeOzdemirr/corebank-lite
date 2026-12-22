package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The SHA-256 of what a list says about an entry, its party type and names in the list's order, in lower-case hex
 * (ADR-0031). A decision about an entry holds only while the digest stays the same.
 */
public record ListEntryDigest(String hex) {

    private static final Pattern SHA_256_HEX = Pattern.compile("[0-9a-f]{64}");

    public ListEntryDigest {
        Objects.requireNonNull(hex, "hex");
        if (!SHA_256_HEX.matcher(hex).matches()) {
            throw new IllegalArgumentException("An entry digest is 64 lower-case hex digits");
        }
    }

    public static ListEntryDigest of(SanctionsListEntry entry) {
        StringBuilder content = new StringBuilder(entry.partyType().name());
        // Each name goes with its length, so that no two different lists of names give the same text.
        entry.names().forEach(name -> content.append('\n').append(name.value().length()).append(':')
                .append(name.value()));
        return new ListEntryDigest(HexFormat.of().formatHex(
                sha256().digest(content.toString().getBytes(StandardCharsets.UTF_8))));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("Every JDK has SHA-256", missing);
        }
    }

    @Override
    public String toString() {
        return hex;
    }
}
