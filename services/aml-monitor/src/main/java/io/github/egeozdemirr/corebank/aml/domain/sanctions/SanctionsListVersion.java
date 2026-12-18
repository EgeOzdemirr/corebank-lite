package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.time.Instant;
import java.util.Objects;

/**
 * What is recorded of each publication loaded (ADR-0031): its source, publication time, file digest, entry count, and
 * who loaded it when. A sanctions alert names the version it matched against (PR 12).
 */
public record SanctionsListVersion(SanctionsListVersionId versionId, SanctionsSource source, Instant publishedAt,
                                   ListDigest digest, int entryCount, String loadedBy, Instant loadedAt) {

    public SanctionsListVersion {
        Objects.requireNonNull(versionId, "versionId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(publishedAt, "publishedAt");
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(loadedBy, "loadedBy");
        Objects.requireNonNull(loadedAt, "loadedAt");
        if (entryCount <= 0) {
            throw new IllegalArgumentException("A loaded list has at least one entry");
        }
        if (loadedBy.isBlank()) {
            throw new IllegalArgumentException("A loaded list names who loaded it");
        }
    }

    /** The version of a list read from a file whose SHA-256 is {@code digest}. */
    public static SanctionsListVersion of(SanctionsList list, ListDigest digest, String loadedBy, Instant loadedAt) {
        return new SanctionsListVersion(SanctionsListVersionId.of(list.source(), digest), list.source(),
                list.publishedAt(), digest, list.entries().size(), loadedBy, loadedAt);
    }
}
