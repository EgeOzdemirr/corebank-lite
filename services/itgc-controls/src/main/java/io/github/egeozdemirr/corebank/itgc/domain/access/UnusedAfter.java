package io.github.egeozdemirr.corebank.itgc.domain.access;

import java.time.Duration;
import java.util.Locale;

/** How long an account may go without a login before the access review reports it. */
public record UnusedAfter(Duration period) {

    public UnusedAfter {
        if (!period.isPositive()) {
            throw new IllegalArgumentException("the period without a login must be positive: " + period);
        }
    }

    /** 60d, or pt90s where it is no whole number of days. */
    public String inWords() {
        return Duration.ofDays(period.toDays()).equals(period) ? period.toDays() + "d"
                : period.toString().toLowerCase(Locale.ROOT);
    }
}
