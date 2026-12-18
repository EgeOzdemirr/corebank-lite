package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** One publication of a list, as read from its file: never empty, each entry id once. */
public record SanctionsList(SanctionsSource source, Instant publishedAt, List<SanctionsListEntry> entries) {

    public SanctionsList {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(publishedAt, "publishedAt");
        entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        if (entries.isEmpty()) {
            throw new InvalidSanctionsListException(source + " has no entry");
        }
        Set<ListEntryId> seen = new HashSet<>();
        for (SanctionsListEntry entry : entries) {
            if (!seen.add(entry.entryId())) {
                throw new InvalidSanctionsListException(source + " lists entry " + entry.entryId() + " twice");
            }
        }
    }
}
