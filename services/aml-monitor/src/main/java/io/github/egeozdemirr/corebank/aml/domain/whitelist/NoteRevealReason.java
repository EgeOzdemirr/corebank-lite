package io.github.egeozdemirr.corebank.aml.domain.whitelist;

/** Why someone opens a whitelist entry's note (ADR-0030); recorded in the audit trail with every opening. */
public enum NoteRevealReason {
    /** A supervisor decides on the proposal, or looks at a decision again. */
    DECISION_REVIEW,
    /** A sample of decisions is taken again by an auditor. */
    AUDIT_SAMPLING,
    INVESTIGATION
}
