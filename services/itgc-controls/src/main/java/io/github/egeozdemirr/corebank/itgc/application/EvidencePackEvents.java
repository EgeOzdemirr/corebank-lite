package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyDestruction;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyReveal;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;

/** Announces what happens to evidence packs and their keys, in the transaction that does it (ADR-0007). */
public interface EvidencePackEvents {

    void generated(PackSummary pack);

    void keyRevealed(KeyReveal reveal);

    void keyDestroyed(KeyDestruction destruction);
}
