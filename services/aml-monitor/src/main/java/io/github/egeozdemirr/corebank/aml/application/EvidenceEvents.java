package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;

/** Announces a pack's digest in the transaction that stores it, so that the audit trail can vouch for it (ADR-0034). */
public interface EvidenceEvents {

    void generated(EvidencePack pack);
}
