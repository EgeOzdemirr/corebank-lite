package io.github.egeozdemirr.corebank.aml.domain.casework;

/** What a case concluded (ADR-0032). */
public enum ClosureOutcome {
    FALSE_POSITIVE,
    /** The alert was right about the activity, and the suspicion was dispelled. */
    TRUE_POSITIVE_NO_REPORT,
    /** The suspicion remains: a suspicious transaction report is drafted. It is simulated and goes nowhere. */
    STR_DRAFTED
}
