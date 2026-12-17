package io.github.egeozdemirr.corebank.generator.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** The days of normal traffic, from a fixed start, so that a run never depends on when it happens. */
public record SimulatedPeriod(Instant start, int days) {

    public SimulatedPeriod {
        Objects.requireNonNull(start, "start");
        Settings.positive(days, "days");
    }

    public Duration length() {
        return Duration.ofDays(days);
    }

    public Instant end() {
        return start.plus(length());
    }

    public Instant day(int index) {
        return start.plus(Duration.ofDays(index));
    }

    /** A moment of the period that leaves {@code reserve} before its end, for a pattern that takes that long. */
    public Instant momentLeaving(Duration reserve, Randomness randomness) {
        Duration room = length().minus(reserve);
        return randomness.within(start, room.isNegative() ? Duration.ZERO : room);
    }
}
