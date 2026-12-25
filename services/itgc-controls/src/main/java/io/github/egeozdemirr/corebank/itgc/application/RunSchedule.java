package io.github.egeozdemirr.corebank.itgc.application;

import java.time.Duration;

/** How often every control runs: the time between the end of a run and the start of the next. */
public record RunSchedule(Duration interval) {

    public RunSchedule {
        if (!interval.isPositive()) {
            throw new IllegalArgumentException("the interval between runs must be positive: " + interval);
        }
    }
}
