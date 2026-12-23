package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.aml.application.DeleteRecordsService;
import io.github.egeozdemirr.corebank.aml.application.DestroyEvidenceKeysService;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * What ends with the retention periods of decided alerts (ADR-0034), named {@code system:aml-case-retention}, on one
 * instance at a time: the keys of a closed case's evidence pack are destroyed ({@code
 * aml_evidence_keys_destroyed_total}), then the records of cases and dismissals are deleted ({@code
 * aml_case_records_deleted_total}). In this order, because a case with a key is not deleted.
 */
@Component
class CaseRetentionJob {

    static final String LOCK_NAME = "aml-case-retention";
    static final String KEYS_DESTROYED = "aml.evidence.keys.destroyed";

    static final String RECORDS_DELETED = "aml.case.records.deleted";

    private static final Logger LOG = LoggerFactory.getLogger(CaseRetentionJob.class);

    private final DestroyEvidenceKeysService keys;
    private final DeleteRecordsService records;
    private final CaseRetentionProperties properties;
    private final ScheduledJobMetrics jobMetrics;
    private final Counter keysDestroyed;
    private final Counter recordsDeleted;

    CaseRetentionJob(DestroyEvidenceKeysService keys, DeleteRecordsService records,
                     CaseRetentionProperties properties, ScheduledJobMetrics jobMetrics, MeterRegistry meters) {
        this.keys = keys;
        this.records = records;
        this.properties = properties;
        this.jobMetrics = jobMetrics;
        keysDestroyed = Counter.builder(KEYS_DESTROYED)
                .description("Keys of evidence packs destroyed when their retention period ended").register(meters);
        recordsDeleted = Counter.builder(RECORDS_DELETED)
                .description("Closed cases and dismissed alerts deleted when their retention period ended")
                .register(meters);
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.case-retention.interval}",
            initialDelayString = "${corebank.aml.case-retention.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.aml.case-retention.lock-at-most-for}")
    void run() {
        jobMetrics.run(LOCK_NAME, () -> {
            int destroyed = Batches.doAll(properties.batchSize(), keys::destroyDueOfParties)
                    + Batches.doAll(properties.batchSize(), keys::destroyDueOfNotes);
            keysDestroyed.increment(destroyed);
            int cases = Batches.doAll(properties.batchSize(), records::deleteDueCases);
            int dismissals = Batches.doAll(properties.batchSize(), records::deleteDueDismissals);
            recordsDeleted.increment(cases + dismissals);
            if (destroyed + cases + dismissals > 0) {
                LOG.info("Case retention finished: {} evidence keys destroyed, {} cases and {} dismissals deleted",
                        destroyed, cases, dismissals);
            }
        });
    }
}
