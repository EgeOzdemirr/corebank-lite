package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Duration;
import java.time.Instant;

/** A time in which a control did not run, from the end of one run to the start of the next. */
public record Pause(Instant from, Instant to) {

    public Duration length() {
        return Duration.between(from, to);
    }

    /** The runs that should have started within the pause; the run that ends it, or is next due, is not missed. */
    long missedRuns(Duration interval) {
        return Math.max(0, length().dividedBy(interval) - 1);
    }
}
