package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The job that compares the whitelist topic with the database (ADR-0031).
 *
 * @param settleTime    how long an entry's own announcement may take before the topic is expected to show it
 * @param interval      how often it runs
 * @param initialDelay  wait after the start before its first run
 * @param lockAtMostFor how long a run's lock holds if its instance dies
 */
@ConfigurationProperties("corebank.aml.whitelist-restatement")
public record WhitelistRestatementProperties(Duration settleTime, Duration interval, Duration initialDelay,
                                             Duration lockAtMostFor) {

    public WhitelistRestatementProperties {
        Objects.requireNonNull(settleTime, "settleTime");
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(initialDelay, "initialDelay");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor");
    }
}
