package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import java.util.Optional;

/** The packs of closed cases, one each, never changed (ADR-0034). */
public interface EvidencePacks {

    void add(EvidencePack pack);

    Optional<EvidencePack> find(CaseId id);
}
