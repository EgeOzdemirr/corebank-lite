package io.github.egeozdemirr.corebank.itgc.application;

/** Where a finding stands. Derived from the runs, never stored: a run that could not run the test changes nothing. */
public enum FindingState {
    /** The latest run that had an answer to its test found it. */
    OPEN,
    /** As OPEN, but its owner accepted the risk, and the acceptance is still in force. */
    RISK_ACCEPTED,
    /** A later run that had an answer to its test no longer found it. */
    RESOLVED
}
