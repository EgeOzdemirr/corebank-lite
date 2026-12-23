package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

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
 * What ends with a closed case's retention periods (ADR-0034), named {@code system:aml-case-retention}, on one instance
 * at a time: the key of its evidence pack is destroyed ({@code aml_evidence_keys_destroyed_total}).
 */
@Component
class CaseRetentionJob {

    static final String LOCK_NAME = "aml-case-retention";
    static final String KEYS_DESTROYED = "aml.evidence.keys.destroyed";

    private static final Logger LOG = LoggerFactory.getLogger(CaseRetentionJob.class);

    private final DestroyEvidenceKeysService keys;
    private final CaseRetentionProperties properties;
    private final ScheduledJobMetrics jobMetrics;
    private final Counter keysDestroyed;

    CaseRetentionJob(DestroyEvidenceKeysService keys, CaseRetentionProperties properties,
                     ScheduledJobMetrics jobMetrics, MeterRegistry meters) {
        this.keys = keys;
        this.properties = properties;
        this.jobMetrics = jobMetrics;
        keysDestroyed = Counter.builder(KEYS_DESTROYED)
                .description("Keys of evidence packs destroyed when their retention period ended").register(meters);
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.case-retention.interval}",
            initialDelayString = "${corebank.aml.case-retention.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.aml.case-retention.lock-at-most-for}")
    void run() {
        jobMetrics.run(LOCK_NAME, () -> {
            int destroyed = Batches.doAll(properties.batchSize(), keys::destroyDue);
            keysDestroyed.increment(destroyed);
            if (destroyed > 0) {
                LOG.info("Case retention finished: {} evidence keys destroyed", destroyed);
            }
        });
    }
}
