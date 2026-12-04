package io.github.egeozdemirr.corebank.audit.application;

/** What happened to a delivered event. */
public enum RecordingOutcome {

    /** Appended to the audit chain. */
    RECORDED,

    /** Already in the audit chain from an earlier delivery; nothing changed. */
    DUPLICATE
}
