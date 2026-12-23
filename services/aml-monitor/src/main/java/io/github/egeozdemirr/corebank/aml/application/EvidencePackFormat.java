package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;

/** Writes the evidence of a closed case into one file (ADR-0034), the notes and the parties each under its key. */
public interface EvidencePackFormat {

    EvidencePack pack(CaseEvidence evidence, PackKeys keys);
}
