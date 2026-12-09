package io.github.egeozdemirr.corebank.outbox;

import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Runs the outbox's scheduled jobs under the service's job monitoring (ADR-0018): {@link OutboxRelay#JOB_NAME} and
 * {@link OutboxCleanup#JOB_NAME} must be monitored, or the service does not start.
 */
public interface OutboxJobs {

    /** Fails if the job has no monitoring settings. */
    void requireMonitored(String job);

    /**
     * Runs the work and records the run: a success when it returns {@code true}; a failure when it returns
     * {@code false} (a failure it handled itself) or throws, in which case the exception is thrown on unchanged.
     */
    void run(String job, BooleanSupplier work);

    /** Jobs monitored by the given functions, typically method references to the service's job metrics. */
    static OutboxJobs of(Consumer<String> requireMonitored, BiConsumer<String, BooleanSupplier> run) {
        Objects.requireNonNull(requireMonitored, "requireMonitored");
        Objects.requireNonNull(run, "run");
        return new OutboxJobs() {

            @Override
            public void requireMonitored(String job) {
                requireMonitored.accept(job);
            }

            @Override
            public void run(String job, BooleanSupplier work) {
                run.accept(job, work);
            }
        };
    }
}
