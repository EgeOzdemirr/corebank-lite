package io.github.egeozdemirr.corebank.aml.domain.casework;

/** What a step of a case did (ADR-0032). */
public enum CaseAction {
    OPENED,
    ALERTS_ADDED,
    /** Repeats of a sanctions match the case already has joined it, without anyone asking. */
    REPEATS_COLLECTED,
    ASSIGNED,
    NOTE_ADDED,
    CLOSURE_PROPOSED,
    CLOSURE_RETURNED,
    CLOSED;

    /** Whether a person took it, so that a decision has to be about the case as it was left. */
    public boolean isTakenByStaff() {
        return this != REPEATS_COLLECTED;
    }

    /** Whether who did it has worked on the case, and so may not decide on its closure. */
    public boolean isAnalystWork() {
        return switch (this) {
            case OPENED, ALERTS_ADDED, ASSIGNED, NOTE_ADDED, CLOSURE_PROPOSED -> true;
            case REPEATS_COLLECTED, CLOSURE_RETURNED, CLOSED -> false;
        };
    }
}
