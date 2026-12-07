package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Which scheduled jobs are monitored and how long each may go without a successful run before the staleness alarm fires
 * (ADR-0018). Startup fails if a job is not listed here, so a new job cannot go unwatched.
 *
 * @param staleAfter per job name, the longest expected gap between two successful runs, with room for a slow run
 */
@ConfigurationProperties("corebank.jobs.monitoring")
public record ScheduledJobMonitoringProperties(Map<String, Duration> staleAfter) {

    public ScheduledJobMonitoringProperties {
        if (staleAfter == null || staleAfter.isEmpty()) {
            throw new IllegalArgumentException("corebank.jobs.monitoring.stale-after must list every scheduled job");
        }
        staleAfter.forEach((job, duration) -> {
            if (duration == null || duration.isNegative() || duration.isZero()) {
                throw new IllegalArgumentException("corebank.jobs.monitoring.stale-after." + job + " must be positive");
            }
        });
        staleAfter = Map.copyOf(staleAfter);
    }
}
