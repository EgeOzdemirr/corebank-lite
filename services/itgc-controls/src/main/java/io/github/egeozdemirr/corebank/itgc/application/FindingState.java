package io.github.egeozdemirr.corebank.itgc.application;

/** Where a finding stands. Derived from the runs, never stored: a run that could not run the test changes nothing. */
public enum FindingState {
    /** The latest run that had an answer to its test found it. */
    OPEN,
    /** A later run that had an answer to its test no longer found it. */
    RESOLVED
}
