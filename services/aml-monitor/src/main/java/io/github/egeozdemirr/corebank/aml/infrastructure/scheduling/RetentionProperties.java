package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The retention job of kept parties (ADR-0030).
 *
 * @param interval      how often it runs
 * @param initialDelay  wait after the start before its first run
 * @param lockAtMostFor how long a run's lock holds if its instance dies
 * @param batchSize     rows per transaction
 */
@ConfigurationProperties("corebank.aml.retention")
public record RetentionProperties(Duration interval, Duration initialDelay, Duration lockAtMostFor, int batchSize) {

    public RetentionProperties {
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(initialDelay, "initialDelay");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor");
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
    }
}
