package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring.ScheduledJobMetrics;
import java.time.Clock;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes published outbox rows once they are older than the retention period, so the table holds the backlog and
 * recent history only. Kafka keeps the events themselves; unpublished rows are never touched. Running on several
 * instances at once is harmless: each statement deletes whatever is still there.
 */
@Component
class OutboxCleanup {

    static final String JOB_NAME = "outbox-cleanup";

    private final JdbcOutboxRelayStore store;
    private final OutboxRelayProperties properties;
    private final Clock clock;
    private final ScheduledJobMetrics jobMetrics;

    OutboxCleanup(JdbcOutboxRelayStore store, OutboxRelayProperties properties, Clock clock,
                  ScheduledJobMetrics jobMetrics) {
        this.store = store;
        this.properties = properties;
        this.clock = clock;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(JOB_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.outbox.relay.cleanup-interval}")
    void cleanUpOnSchedule() {
        if (properties.enabled()) {
            jobMetrics.run(JOB_NAME, this::deleteExpired);
        }
    }

    /** Deletes in small statements, each in its own transaction, until nothing expired is left. */
    void deleteExpired() {
        Instant cutoff = clock.instant().minus(properties.retention());
        int deleted = store.deletePublishedBefore(cutoff, properties.cleanupBatchSize());
        while (deleted == properties.cleanupBatchSize()) {
            deleted = store.deletePublishedBefore(cutoff, properties.cleanupBatchSize());
        }
    }
}
