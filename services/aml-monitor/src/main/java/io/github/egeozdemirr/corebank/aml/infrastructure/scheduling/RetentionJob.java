package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.aml.application.ErasePartiesService;
import io.github.egeozdemirr.corebank.aml.infrastructure.persistence.JdbcPersonalDataKeys;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The retention of kept parties (ADR-0030), named {@code system:aml-retention}, on one instance at a time: erases the
 * parties whose erase-after time has come and counts the rows each field key still protects. The time is set when a
 * case closes (a later step), so until then nothing is erased.
 */
@Component
class RetentionJob {

    static final String LOCK_NAME = "aml-retention";

    private static final Logger LOG = LoggerFactory.getLogger(RetentionJob.class);

    private final ErasePartiesService erase;
    private final JdbcPersonalDataKeys keys;
    private final PersonalDataMetrics metrics;
    private final ScheduledJobMetrics jobMetrics;
    private final RetentionProperties properties;

    RetentionJob(ErasePartiesService erase, JdbcPersonalDataKeys keys, PersonalDataMetrics metrics,
                 ScheduledJobMetrics jobMetrics, RetentionProperties properties) {
        this.erase = erase;
        this.keys = keys;
        this.metrics = metrics;
        this.jobMetrics = jobMetrics;
        this.properties = properties;
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.retention.interval}",
            initialDelayString = "${corebank.aml.retention.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.aml.retention.lock-at-most-for}")
    void run() {
        jobMetrics.run(LOCK_NAME, () -> {
            int erased = 0;
            int done;
            do {
                done = erase.eraseDue(properties.batchSize());
                erased += done;
            } while (done == properties.batchSize());
            metrics.erased(erased);
            metrics.rowsByKey(keys.rowsByKey());
            if (erased > 0) {
                LOG.info("Retention finished: the parties of {} transfers erased", erased);
            }
        });
    }
}
