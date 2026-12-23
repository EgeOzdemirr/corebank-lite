package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;

/**
 * Learns that a case stayed open because its evidence could not be kept (ADR-0034), whatever became of its transaction.
 */
public interface EvidenceFailures {

    void notKept(CaseId id);
}
