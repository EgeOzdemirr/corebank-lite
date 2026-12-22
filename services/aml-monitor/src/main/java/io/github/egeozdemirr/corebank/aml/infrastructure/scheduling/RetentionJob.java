package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.aml.application.ErasePartiesService;
import io.github.egeozdemirr.corebank.aml.application.EraseWhitelistNotesService;
import io.github.egeozdemirr.corebank.aml.infrastructure.persistence.JdbcPersonalDataKeys;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import java.util.function.IntUnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The retention of personal data (ADR-0030), named {@code system:aml-retention}, on one instance at a time: erases the
 * kept parties whose erase-after time has come and the notes of whitelist entries that ended long enough ago
 * (ADR-0031), and counts the rows each field key still protects. The parties' time is set when a case closes (a later
 * step), so until then none of them is erased.
 */
@Component
class RetentionJob {

    static final String LOCK_NAME = "aml-retention";

    private static final Logger LOG = LoggerFactory.getLogger(RetentionJob.class);

    private final ErasePartiesService eraseParties;
    private final EraseWhitelistNotesService eraseNotes;
    private final JdbcPersonalDataKeys keys;
    private final PersonalDataMetrics metrics;
    private final ScheduledJobMetrics jobMetrics;
    private final RetentionProperties properties;

    RetentionJob(ErasePartiesService eraseParties, EraseWhitelistNotesService eraseNotes, JdbcPersonalDataKeys keys,
                 PersonalDataMetrics metrics, ScheduledJobMetrics jobMetrics, RetentionProperties properties) {
        this.eraseParties = eraseParties;
        this.eraseNotes = eraseNotes;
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
            int erased = inBatches(eraseParties::eraseDue);
            int notes = inBatches(eraseNotes::eraseDue);
            metrics.erased(erased);
            metrics.notesErased(notes);
            metrics.rowsByKey(keys.rowsByKey());
            if (erased > 0 || notes > 0) {
                LOG.info("Retention finished: the parties of {} transfers and {} whitelist notes erased", erased,
                        notes);
            }
        });
    }

    /** A full batch means there may be more. */
    private int inBatches(IntUnaryOperator erase) {
        int total = 0;
        int done;
        do {
            done = erase.applyAsInt(properties.batchSize());
            total += done;
        } while (done == properties.batchSize());
        return total;
    }
}
