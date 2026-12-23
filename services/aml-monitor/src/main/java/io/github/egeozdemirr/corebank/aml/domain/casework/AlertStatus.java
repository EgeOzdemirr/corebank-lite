package io.github.egeozdemirr.corebank.aml.domain.casework;

/** Where a stored alert stands (ADR-0032). It is derived from what was decided, never stored on the alert. */
public enum AlertStatus {
    /** Waits for an analyst, also after a supervisor overturned its dismissal. */
    NEW,
    DISMISSED,
    IN_CASE
}
