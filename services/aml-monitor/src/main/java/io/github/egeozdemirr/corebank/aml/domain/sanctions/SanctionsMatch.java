package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.Objects;

/**
 * The listed entry a party's name matched best (ADR-0031): its list and the version of it, its id in that list and how
 * alike the names are. Identifiers and the similarity only: neither the party's name nor the listed one.
 */
public record SanctionsMatch(SanctionsSource source, SanctionsListVersionId listVersion, ListEntryId entry,
                             Similarity similarity) {

    public SanctionsMatch {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(listVersion, "listVersion");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(similarity, "similarity");
    }
}
