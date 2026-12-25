package io.github.egeozdemirr.corebank.itgc.application;

/** How much a run tested and found; the accepted findings are among the findings. */
public record RunCounts(int population, int findings, int acceptedFindings) {

    public static final RunCounts NONE = new RunCounts(0, 0, 0);
}
