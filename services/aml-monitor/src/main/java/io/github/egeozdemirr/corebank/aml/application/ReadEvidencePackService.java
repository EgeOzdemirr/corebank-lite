package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Hands out the evidence pack of a closed case; each one is recorded with who took it and why (ADR-0038). */
@Service
public class ReadEvidencePackService {

    private final EvidencePacks packs;
    private final RecordViewService views;

    public ReadEvidencePackService(EvidencePacks packs, RecordViewService views) {
        this.packs = packs;
        this.views = views;
    }

    @Transactional
    public EvidencePack packOf(CaseId id, Viewer viewer) {
        ViewReason reason = viewer.statedReason();
        EvidencePack pack = packs.find(id).orElseThrow(CaseRefusedException::noEvidencePack);
        views.shown(viewer, reason, ViewedItems.of(pack));
        return pack;
    }
}
