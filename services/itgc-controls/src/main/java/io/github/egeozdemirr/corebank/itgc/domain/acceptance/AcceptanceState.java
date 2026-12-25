package io.github.egeozdemirr.corebank.itgc.domain.acceptance;

/** Whether an acceptance counts on a day. */
public enum AcceptanceState {
    NOT_YET_IN_FORCE,
    IN_FORCE,
    /** Its findings are open again. */
    EXPIRED
}
