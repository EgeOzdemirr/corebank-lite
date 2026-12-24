package io.github.egeozdemirr.corebank.itgc.application;

/** How many items of a population an auditor gets to test again by hand. */
public record SamplingPolicy(int size) {

    public SamplingPolicy {
        if (size <= 0) {
            throw new IllegalArgumentException("the sample size must be positive: " + size);
        }
    }
}
