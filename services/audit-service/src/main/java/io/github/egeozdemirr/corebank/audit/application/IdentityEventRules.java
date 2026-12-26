package io.github.egeozdemirr.corebank.audit.application;

import java.time.Duration;
import java.util.Objects;

/**
 * How the identity provider's events are read.
 *
 * @param pageSize  events read and recorded at a time
 * @param overlap   how far back every run reads again, for events stored late
 * @param retention how long the identity provider keeps events
 */
public record IdentityEventRules(int pageSize, Duration overlap, Duration retention) {

    public IdentityEventRules {
        Objects.requireNonNull(overlap, "overlap");
        Objects.requireNonNull(retention, "retention");
        if (pageSize <= 0) {
            throw new IllegalArgumentException("The page size must be positive");
        }
        if (overlap.compareTo(retention) >= 0) {
            throw new IllegalArgumentException("The overlap must be shorter than the retention");
        }
    }
}
