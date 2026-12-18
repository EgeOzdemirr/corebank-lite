package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records a publication of a sanctions list (ADR-0031). A file loaded before, by this instance or another, is the
 * version recorded then, with the time and loader of that first load.
 */
@Service
public class LoadSanctionsListService {

    private final SanctionsListStore store;
    private final Clock clock;

    public LoadSanctionsListService(SanctionsListStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Transactional
    public LoadedSanctionsList load(SanctionsList list, ListDigest digest, String loadedBy) {
        SanctionsListVersion version = SanctionsListVersion.of(list, digest, loadedBy, clock.instant());
        boolean added = store.addIfAbsent(version, list.entries());
        SanctionsListVersion recorded = store.find(version.versionId())
                .orElseThrow(() -> new IllegalStateException("Sanctions list version " + version.versionId()
                        + " was not recorded"));
        return new LoadedSanctionsList(recorded, added);
    }

    /** A recorded version, and whether this load recorded it. */
    public record LoadedSanctionsList(SanctionsListVersion version, boolean added) {
    }
}
