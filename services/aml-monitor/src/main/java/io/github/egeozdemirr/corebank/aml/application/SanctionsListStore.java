package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import java.util.List;
import java.util.Optional;

/** The loaded publications of the sanctions lists and their entries, kept for good (ADR-0031). */
public interface SanctionsListStore {

    /**
     * Adds a version with its entries unless a version of that id is there already.
     *
     * @return whether it was added
     */
    boolean addIfAbsent(SanctionsListVersion version, List<SanctionsListEntry> entries);

    Optional<SanctionsListVersion> find(SanctionsListVersionId versionId);
}
