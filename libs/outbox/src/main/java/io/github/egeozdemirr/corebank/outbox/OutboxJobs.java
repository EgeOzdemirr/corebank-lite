package io.github.egeozdemirr.corebank.outbox;

import java.util.function.BooleanSupplier;

/**
 * Runs the outbox's scheduled jobs under the service's job monitoring (ADR-0018): {@link OutboxRelay#JOB_NAME} and
 * {@link OutboxCleanup#JOB_NAME} must be monitored, or the service does not start.
 */
public interface OutboxJobs {

    /** Fails if the job has no monitoring settings. */
    void requireMonitored(String job);

    /** Runs the work and records the run; an exception is recorded as a failure and thrown on unchanged. */
    void run(String job, Runnable work);

    /** Like {@link #run}, for work that reports with {@code false} a failure it handled itself. */
    void runReportingSuccess(String job, BooleanSupplier work);
}
