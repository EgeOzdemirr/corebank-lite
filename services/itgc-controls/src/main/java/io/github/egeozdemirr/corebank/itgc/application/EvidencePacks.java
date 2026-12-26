package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every evidence pack ever made; append-only. */
public interface EvidencePacks {

    void add(EvidencePack pack);

    Optional<EvidencePack> find(UUID id);

    /** The latest packs, newest first. */
    List<PackSummary> latest(int limit);
}
