package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyReveal;

/** Announces what happens to a pack and its key, in the transaction of the change (ADR-0034). Never the key. */
public interface EvidenceEvents {

    /** With the pack's digest, so that the audit trail can vouch for it. */
    void generated(EvidencePack pack);

    void keyRevealed(KeyReveal reveal);

    void keyDestroyed(KeyDestruction destruction);
}
