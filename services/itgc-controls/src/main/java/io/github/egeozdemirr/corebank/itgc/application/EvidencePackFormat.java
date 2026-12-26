package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;

/** Writes the evidence of a period as a file that can be read, and checked, without this service. */
public interface EvidencePackFormat {

    /** @param key encrypts everything in the pack that names or describes a person */
    EvidencePack pack(PeriodEvidence evidence, EvidenceKey key);
}
