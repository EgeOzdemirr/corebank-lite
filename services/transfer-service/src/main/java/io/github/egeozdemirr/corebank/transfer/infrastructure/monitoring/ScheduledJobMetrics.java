package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Records every run of a scheduled job (ADR-0008, ADR-0018): its duration per outcome, the times of its last success
 * and its last failure, since when this instance watches the job, and how long the job may go without a success. A
 * run skipped because another instance holds the job's ShedLock lock never reaches this class, so it counts neither as
 * a success nor as a failure.
 *
 * <p>Every series exists from startup: both outcomes at zero runs, and the last success and failure at zero (none
 * yet). The values live in memory and start again at zero after a restart; the alarms therefore take the newest
 * success from Prometheus's history, not from the current value (ADR-0018). A job is failing while its last failure is
 * newer than its last success: a failure the next run repairs never raises an alarm.
 */
public final class ScheduledJobMetrics {

    static final String RUN_METER = "corebank.jobs.run";
    static final String LAST_SUCCESS_METER = "corebank.jobs.last.success";
    static final String LAST_FAILURE_METER = "corebank.jobs.last.failure";
    static final String MONITORED_SINCE_METER = "corebank.jobs.monitored.since";
    static final String STALE_AFTER_METER = "corebank.jobs.stale.after";
    /** Not "job": Prometheus gives that label to the scrape job. */
    static final String JOB_TAG = "task";
    static final String OUTCOME_TAG = "outcome";
    static final String SUCCESS = "success";
    static final String FAILURE = "failure";
    private static final String SECONDS = "seconds";

    private final MeterRegistry meters;
    private final Clock clock;
    private final Map<String, MonitoredJob> jobs;

    public ScheduledJobMetrics(MeterRegistry meters, Clock clock, ScheduledJobMonitoringProperties properties) {
        this.meters = meters;
        this.clock = clock;
        this.jobs = properties.staleAfter().entrySet().stream().collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey, job -> new MonitoredJob(job.getKey(), job.getValue())));
    }

    /** Called by every job when it is created, so a job without a staleness limit stops the startup. */
    public void requireMonitored(String job) {
        if (!jobs.containsKey(job)) {
            throw new IllegalStateException("Scheduled job " + job + " has no corebank.jobs.monitoring.stale-after");
        }
    }

    /** Runs the job's work and records the run; an exception is recorded as a failure and thrown on unchanged. */
    public void run(String job, Runnable work) {
        runWithOutcome(job, () -> {
            work.run();
            return RunOutcome.SUCCEEDED;
        });
    }

    /** Like {@link #run}, for work that reports a failure it handled itself instead of throwing. */
    public void runWithOutcome(String job, Supplier<RunOutcome> work) {
        requireMonitored(job);
        MonitoredJob monitored = jobs.get(job);
        Timer.Sample sample = Timer.start(meters);
        boolean succeeded = false;
        try {
            succeeded = work.get() == RunOutcome.SUCCEEDED;
        } finally {
            // An exception leaves succeeded false and passes on to the scheduler unchanged.
            if (succeeded) {
                monitored.succeeded(sample);
            } else {
                monitored.failed(sample);
            }
        }
    }

    private final class MonitoredJob {

        private final Timer successes;
        private final Timer failures;
        private final long monitoredSinceEpochSecond = clock.instant().getEpochSecond();
        private final AtomicLong lastSuccessEpochSecond = new AtomicLong();
        private final AtomicLong lastFailureEpochSecond = new AtomicLong();

        private MonitoredJob(String job, Duration staleAfter) {
            successes = runTimer(job, SUCCESS);
            failures = runTimer(job, FAILURE);
            Gauge.builder(LAST_SUCCESS_METER, lastSuccessEpochSecond, AtomicLong::get)
                    .description("Unix time of the job's last successful run on this instance; zero if none")
                    .tag(JOB_TAG, job)
                    .baseUnit(SECONDS)
                    .register(meters);
            Gauge.builder(LAST_FAILURE_METER, lastFailureEpochSecond, AtomicLong::get)
                    .description("Unix time of the job's last failed run on this instance; zero if none")
                    .tag(JOB_TAG, job)
                    .baseUnit(SECONDS)
                    .register(meters);
            Gauge.builder(MONITORED_SINCE_METER, this, monitored -> monitored.monitoredSinceEpochSecond)
                    .description("Unix time this instance started watching the job: the staleness clock of a job "
                            + "that never succeeded starts at the earliest of these")
                    .tag(JOB_TAG, job)
                    .baseUnit(SECONDS)
                    .register(meters);
            Gauge.builder(STALE_AFTER_METER, staleAfter, Duration::toSeconds)
                    .description("How long the job may go without a successful run before it counts as stuck")
                    .tag(JOB_TAG, job)
                    .baseUnit(SECONDS)
                    .register(meters);
        }

        private void succeeded(Timer.Sample sample) {
            sample.stop(successes);
            lastSuccessEpochSecond.set(clock.instant().getEpochSecond());
        }

        private void failed(Timer.Sample sample) {
            sample.stop(failures);
            lastFailureEpochSecond.set(clock.instant().getEpochSecond());
        }

        private Timer runTimer(String job, String outcome) {
            return Timer.builder(RUN_METER)
                    .description("Runs of a scheduled job and their duration, per outcome")
                    .tag(JOB_TAG, job)
                    .tag(OUTCOME_TAG, outcome)
                    .register(meters);
        }
    }
}
