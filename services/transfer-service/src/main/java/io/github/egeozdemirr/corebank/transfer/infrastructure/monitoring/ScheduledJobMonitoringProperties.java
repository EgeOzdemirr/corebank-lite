package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Which scheduled jobs are monitored and how long each may go without a successful run before the staleness alarm fires
 * (ADR-0018). Startup fails if a job is not listed here, so a new job cannot go unwatched.
 *
 * @param staleAfter per job name, the longest expected gap between two successful runs, with room for a slow run;
 *                   shorter than {@link #ALARM_LOOKBACK}, the history the staleness alarm reads
 */
@ConfigurationProperties("corebank.jobs.monitoring")
public record ScheduledJobMonitoringProperties(Map<String, Duration> staleAfter) {

    /** How far back CorebankJobStale looks for the last success (infra/prometheus/rules/corebank-jobs.yml). */
    public static final Duration ALARM_LOOKBACK = Duration.ofDays(7);

    public ScheduledJobMonitoringProperties {
        if (staleAfter == null || staleAfter.isEmpty()) {
            throw new IllegalArgumentException("corebank.jobs.monitoring.stale-after must list every scheduled job");
        }
        staleAfter.forEach((job, duration) -> {
            if (duration == null || duration.isNegative() || duration.isZero()) {
                throw new IllegalArgumentException("corebank.jobs.monitoring.stale-after." + job + " must be positive");
            }
            if (duration.compareTo(ALARM_LOOKBACK) >= 0) {
                throw new IllegalArgumentException("corebank.jobs.monitoring.stale-after." + job
                        + " must be shorter than the alarm's lookback of " + ALARM_LOOKBACK.toDays() + " days");
            }
        });
        staleAfter = Map.copyOf(staleAfter);
    }
}
