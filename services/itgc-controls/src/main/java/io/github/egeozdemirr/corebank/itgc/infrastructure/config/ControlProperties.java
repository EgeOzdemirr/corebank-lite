package io.github.egeozdemirr.corebank.itgc.infrastructure.config;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How the controls run (ADR-0033).
 *
 * @param sampleSize    items of each population an auditor tests again by hand
 * @param interval      time between the end of a control's run and its next start
 * @param initialDelay  time from startup to the first run
 * @param lockAtMostFor longest a run may hold its cluster-wide lock, should an instance die while running
 */
@ConfigurationProperties("corebank.itgc.controls")
public record ControlProperties(int sampleSize, Duration interval, Duration initialDelay, Duration lockAtMostFor) {

    public ControlProperties {
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(initialDelay, "initialDelay");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor");
    }
}
