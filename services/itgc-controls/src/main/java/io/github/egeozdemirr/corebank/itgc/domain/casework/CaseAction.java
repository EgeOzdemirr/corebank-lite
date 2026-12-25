package io.github.egeozdemirr.corebank.itgc.domain.casework;

/**
 * What a step of a case did, as the monitoring announces it (ADR-0032). This is the controls' own reading of it, not
 * the monitoring's: whether a step is work on the case is what they test.
 */
public enum CaseAction {
    OPENED(true),
    ALERTS_ADDED(true),
    REPEATS_COLLECTED(false),
    ASSIGNED(true),
    NOTE_ADDED(true),
    CLOSURE_PROPOSED(true),
    CLOSURE_RETURNED(false),
    CLOSED(false);

    private final boolean work;

    CaseAction(boolean work) {
        this.work = work;
    }

    /** Whether whoever did it may no longer decide on the closure. */
    boolean isWork() {
        return work;
    }
}
