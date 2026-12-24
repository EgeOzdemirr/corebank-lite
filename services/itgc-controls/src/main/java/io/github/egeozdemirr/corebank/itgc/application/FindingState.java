package io.github.egeozdemirr.corebank.itgc.application;

/** Where a finding stands. Derived from the runs, never stored: a run without a verdict changes nothing. */
public enum FindingState {
    /** The control's latest run with a verdict found it. */
    OPEN,
    /** A later run with a verdict no longer found it. */
    RESOLVED
}
