package io.github.egeozdemirr.corebank.aml.domain.casework;

/** Where a case stands (ADR-0032). */
public enum CaseStatus {
    /** Opened, and nobody has taken it on. */
    OPEN,
    UNDER_REVIEW,
    /** The assigned analyst proposed an outcome; nothing about the case changes until a supervisor decides. */
    PENDING_CLOSURE,
    CLOSED;

    /** Whether alerts and notes may be added and the case may change hands. */
    public boolean isWorkedOn() {
        return this == OPEN || this == UNDER_REVIEW;
    }
}
