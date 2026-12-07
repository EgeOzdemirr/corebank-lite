package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.support.MutableClock;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ScheduledJobMetricsTest {

    private static final String JOB = "posting-recovery";
    private static final Duration STALE_AFTER = Duration.ofMinutes(10);
    private static final Instant STARTED = Instant.parse("2026-12-07T09:00:00Z");
    private static final Instant FINISHED = STARTED.plusSeconds(30);

    private final MeterRegistry meters = new SimpleMeterRegistry();
    private final MutableClock clock = new MutableClock(STARTED);
    private final ScheduledJobMetrics metrics = new ScheduledJobMetrics(meters, clock,
            new ScheduledJobMonitoringProperties(Map.of(JOB, STALE_AFTER)));

    @Test
    void everySeriesExistsFromStartup_noRunsNoSuccessNoFailure() {
        assertThat(runs(ScheduledJobMetrics.SUCCESS)).isZero();
        assertThat(runs(ScheduledJobMetrics.FAILURE)).isZero();
        assertThat(lastSuccess()).isZero();
        assertThat(lastFailure()).isZero();
        assertThat(gauge(ScheduledJobMetrics.MONITORED_SINCE_METER).longValue()).isEqualTo(STARTED.getEpochSecond());
        assertThat(gauge(ScheduledJobMetrics.STALE_AFTER_METER).longValue()).isEqualTo(STALE_AFTER.toSeconds());
    }

    @Test
    void successfulRun_isCountedAndMovesTheLastSuccess() {
        metrics.run(JOB, () -> clock.setInstant(FINISHED));

        assertThat(runs(ScheduledJobMetrics.SUCCESS)).isOne();
        assertThat(runs(ScheduledJobMetrics.FAILURE)).isZero();
        assertThat(lastSuccess()).isEqualTo(FINISHED.getEpochSecond());
    }

    @Test
    void throwingRun_isAFailureAndTheExceptionReachesTheScheduler() {
        IllegalStateException databaseDown = new IllegalStateException("database down");

        assertThatThrownBy(() -> metrics.run(JOB, () -> {
            clock.setInstant(FINISHED);
            throw databaseDown;
        })).isSameAs(databaseDown);

        assertThat(runs(ScheduledJobMetrics.FAILURE)).isOne();
        assertThat(runs(ScheduledJobMetrics.SUCCESS)).isZero();
        assertThat(lastSuccess()).isZero();
        assertThat(lastFailure()).isEqualTo(FINISHED.getEpochSecond());
    }

    @Test
    void runReportingAFailure_isAFailureWithoutAnException() {
        metrics.runWithOutcome(JOB, () -> {
            clock.setInstant(FINISHED);
            return RunOutcome.FAILED;
        });

        assertThat(runs(ScheduledJobMetrics.FAILURE)).isOne();
        assertThat(runs(ScheduledJobMetrics.SUCCESS)).isZero();
        assertThat(lastSuccess()).isZero();
        assertThat(lastFailure()).isEqualTo(FINISHED.getEpochSecond());
    }

    /** The alarm compares the two times: a success after a failure ends it. */
    @Test
    void successAfterAFailure_isNewerThanTheFailure() {
        metrics.runWithOutcome(JOB, () -> RunOutcome.FAILED);
        clock.setInstant(FINISHED);

        metrics.run(JOB, () -> { });

        assertThat(lastSuccess()).isGreaterThan(lastFailure());
    }

    @Test
    void runReportingSuccess_isASuccess() {
        metrics.runWithOutcome(JOB, () -> RunOutcome.SUCCEEDED);

        assertThat(runs(ScheduledJobMetrics.SUCCESS)).isOne();
    }

    @Test
    void jobWithoutAStalenessLimit_isRefused() {
        assertThatThrownBy(() -> metrics.requireMonitored("unlisted-job"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unlisted-job");
        assertThatThrownBy(() -> metrics.run("unlisted-job", () -> { }))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void limits_mustBeListedAndPositive() {
        assertThatThrownBy(() -> new ScheduledJobMonitoringProperties(Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ScheduledJobMonitoringProperties(Map.of(JOB, Duration.ZERO)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(JOB);
        assertThatThrownBy(() -> new ScheduledJobMonitoringProperties(Map.of(JOB, Duration.ofSeconds(-1))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ScheduledJobMonitoringProperties(
                Map.of(JOB, ScheduledJobMonitoringProperties.ALARM_LOOKBACK)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lookback");
    }

    private long runs(String outcome) {
        return meters.get(ScheduledJobMetrics.RUN_METER).tag(ScheduledJobMetrics.JOB_TAG, JOB)
                .tag(ScheduledJobMetrics.OUTCOME_TAG, outcome).timer().count();
    }

    private long lastSuccess() {
        return gauge(ScheduledJobMetrics.LAST_SUCCESS_METER).longValue();
    }

    private long lastFailure() {
        return gauge(ScheduledJobMetrics.LAST_FAILURE_METER).longValue();
    }

    private Number gauge(String name) {
        return meters.get(name).tag(ScheduledJobMetrics.JOB_TAG, JOB).gauge().value();
    }
}
