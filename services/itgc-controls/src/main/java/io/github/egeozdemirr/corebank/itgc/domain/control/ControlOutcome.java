package io.github.egeozdemirr.corebank.itgc.domain.control;

/** What a run says about its control. */
public enum ControlOutcome {
    /** The whole population was tested, there was something to test, and nothing was found. */
    EFFECTIVE,
    /** At least one finding, whatever is decided about it later. */
    NOT_EFFECTIVE,
    /**
     * The control could not read what it tests, had nothing to test, or found nothing but could not run each of its
     * tests: no verdict, and never a clean one.
     */
    SOURCE_UNAVAILABLE
}
