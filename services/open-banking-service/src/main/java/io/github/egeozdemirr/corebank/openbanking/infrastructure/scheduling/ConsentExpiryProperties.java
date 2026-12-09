package io.github.egeozdemirr.corebank.openbanking.infrastructure.scheduling;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The consent expiry job (ADR-0026).
 *
 * @param interval       time between the end of one run and the start of the next
 * @param initialDelay   time from startup to the first run
 * @param batchSize      consents read at a time
 * @param lockAtMostFor  longest a run may hold the cluster-wide lock, should an instance die while running
 */
@ConfigurationProperties("corebank.consents.expiry")
public record ConsentExpiryProperties(Duration interval, Duration initialDelay, int batchSize,
                                      Duration lockAtMostFor) {

    public ConsentExpiryProperties {
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(initialDelay, "initialDelay");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor");
        if (batchSize <= 0) {
            throw new IllegalArgumentException("corebank.consents.expiry.batch-size must be positive");
        }
    }
}
