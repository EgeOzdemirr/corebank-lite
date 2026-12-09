package io.github.egeozdemirr.corebank.outbox;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/** Records how each run of a job ended, as the services' job metrics would (ADR-0018). */
final class RecordingOutboxJobs implements OutboxJobs {

    private static final Set<String> MONITORED = Set.of(OutboxRelay.JOB_NAME, OutboxCleanup.JOB_NAME);

    private final List<String> runs = new CopyOnWriteArrayList<>();

    @Override
    public void requireMonitored(String job) {
        if (!MONITORED.contains(job)) {
            throw new IllegalStateException("Scheduled job " + job + " is not monitored");
        }
    }

    @Override
    public void run(String job, Runnable work) {
        runReportingSuccess(job, () -> {
            work.run();
            return true;
        });
    }

    @Override
    public void runReportingSuccess(String job, BooleanSupplier work) {
        requireMonitored(job);
        boolean succeeded = false;
        try {
            succeeded = work.getAsBoolean();
        } finally {
            runs.add(job + (succeeded ? " succeeded" : " failed"));
        }
    }

    List<String> runs() {
        return List.copyOf(runs);
    }

    void forget() {
        runs.clear();
    }
}
