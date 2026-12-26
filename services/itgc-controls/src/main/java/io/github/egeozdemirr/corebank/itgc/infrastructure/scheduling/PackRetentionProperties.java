package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The job that destroys the evidence packs' keys (ADR-0034).
 *
 * @param interval      time between the end of a run and the next one
 * @param initialDelay  wait after the start before its first run
 * @param lockAtMostFor how long a run's lock holds if its instance dies
 * @param batchSize     keys per transaction
 */
@ConfigurationProperties("corebank.itgc.pack-retention")
record PackRetentionProperties(Duration interval, Duration initialDelay, Duration lockAtMostFor, int batchSize) {

    PackRetentionProperties {
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(initialDelay, "initialDelay");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor");
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
    }
}
