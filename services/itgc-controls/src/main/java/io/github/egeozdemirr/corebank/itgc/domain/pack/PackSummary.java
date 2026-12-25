package io.github.egeozdemirr.corebank.itgc.domain.pack;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * An evidence pack without its content.
 *
 * @param periodVersion  the version of the audit period it covers
 * @param coversFrom     the start of that period
 * @param createdBy      who had it made
 * @param createdAt      when, which is also the moment up to which it covers the period
 * @param manifestSha256 stands for the whole pack: the manifest names every other file with its digest
 */
public record PackSummary(UUID id, int periodVersion, Instant coversFrom, String createdBy, Instant createdAt,
                          String manifestSha256) {

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    public PackSummary {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(coversFrom, "coversFrom");
        Objects.requireNonNull(createdBy, "createdBy");
        Objects.requireNonNull(createdAt, "createdAt");
        if (!SHA_256.matcher(manifestSha256).matches()) {
            throw new IllegalArgumentException("not a SHA-256 digest: " + manifestSha256);
        }
    }
}
