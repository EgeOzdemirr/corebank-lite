package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The job that screens account holders again when a list or R05's version changed (ADR-0031, K7).
 *
 * @param settleTime    how long after a holder was stored detection's own alert on the opening may take to be stored
 * @param interval      how often it runs; a run with nothing new to compare does nothing
 * @param initialDelay  wait after the start before its first run
 * @param lockAtMostFor how long a run's lock holds if its instance dies
 * @param batchSize     holders per transaction
 */
@ConfigurationProperties("corebank.aml.rescreening")
public record RescreeningProperties(Duration settleTime, Duration interval, Duration initialDelay,
                                    Duration lockAtMostFor, int batchSize) {

    public RescreeningProperties {
        Objects.requireNonNull(settleTime, "settleTime");
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(initialDelay, "initialDelay");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor");
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
    }
}
