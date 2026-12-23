package io.github.egeozdemirr.corebank.aml.domain.casework;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * How long the record of a decided alert is kept, whatever the decision (K6): the case with its steps, notes, alerts
 * and evidence pack, or the dismissal with its note and alert. The period comes from configuration, pending legal
 * confirmation.
 */
public record RecordRetention(Duration period) {

    public RecordRetention {
        Objects.requireNonNull(period, "period");
        if (!period.isPositive()) {
            throw new IllegalArgumentException("a record is kept for some time");
        }
    }

    /** A record decided at this moment or before it is due for deletion. */
    public Instant decidedBefore(Instant now) {
        return now.minus(period);
    }
}
