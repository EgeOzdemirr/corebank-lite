package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;

/** Writes the evidence of a closed case into one file (ADR-0034), what may describe a person under the key. */
public interface EvidencePackFormat {

    EvidencePack pack(CaseEvidence evidence, EvidenceKey key);
}
