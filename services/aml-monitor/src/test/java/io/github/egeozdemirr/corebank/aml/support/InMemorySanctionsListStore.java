package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.application.SanctionsListStore;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The sanctions list store as the database keeps it: a version is added once, with its entries. */
public final class InMemorySanctionsListStore implements SanctionsListStore {

    private final Map<SanctionsListVersionId, SanctionsListVersion> versions = new LinkedHashMap<>();
    private final Map<SanctionsListVersionId, List<SanctionsListEntry>> entries = new LinkedHashMap<>();

    @Override
    public boolean addIfAbsent(SanctionsListVersion version, List<SanctionsListEntry> listEntries) {
        if (versions.putIfAbsent(version.versionId(), version) != null) {
            return false;
        }
        entries.put(version.versionId(), List.copyOf(listEntries));
        return true;
    }

    @Override
    public Optional<SanctionsListVersion> find(SanctionsListVersionId versionId) {
        return Optional.ofNullable(versions.get(versionId));
    }

    public List<SanctionsListEntry> entriesOf(SanctionsListVersionId versionId) {
        return entries.getOrDefault(versionId, List.of());
    }

    public int versionCount() {
        return versions.size();
    }
}
