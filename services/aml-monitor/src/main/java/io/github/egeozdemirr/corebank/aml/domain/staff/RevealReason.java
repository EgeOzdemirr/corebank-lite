package io.github.egeozdemirr.corebank.aml.domain.staff;

/** Why someone opens a note or a transfer's parties (ADR-0030); recorded in the audit trail with every opening. */
public enum RevealReason {
    /** A supervisor decides on the proposal, or looks at a decision again. */
    DECISION_REVIEW,
    /** A sample of decisions is taken again by an auditor. */
    AUDIT_SAMPLING,
    INVESTIGATION
}
