package io.github.egeozdemirr.corebank.aml.domain.casework;

/** Why a supervisor sends a proposed closure back (ADR-0032). */
public enum ReturnReason implements CaseReason {
    INSUFFICIENT_EVIDENCE,
    WRONG_OUTCOME,
    MORE_ALERTS_TO_EXAMINE
}
