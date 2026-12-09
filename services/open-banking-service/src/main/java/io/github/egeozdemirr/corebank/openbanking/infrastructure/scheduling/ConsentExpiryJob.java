package io.github.egeozdemirr.corebank.openbanking.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.github.egeozdemirr.corebank.openbanking.application.ConsentRecorder;
import io.github.egeozdemirr.corebank.openbanking.application.ExpireConsentsService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Closes consents whose time is up, on one instance at a time (ADR-0008, ADR-0026). Each one is published as
 * {@code ConsentClosed} with reason {@code EXPIRED} by {@code system:consent-expiry}. A missed run is caught up by
 * the next: it expires everything due by then.
 */
@Component
class ConsentExpiryJob {

    static final String LOCK_NAME = ConsentRecorder.EXPIRY_JOB;

    private static final Logger LOG = LoggerFactory.getLogger(ConsentExpiryJob.class);

    private final ExpireConsentsService service;
    private final ConsentExpiryProperties properties;
    private final ScheduledJobMetrics jobMetrics;

    ConsentExpiryJob(ExpireConsentsService service, ConsentExpiryProperties properties,
                     ScheduledJobMetrics jobMetrics) {
        this.service = service;
        this.properties = properties;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.consents.expiry.interval}",
            initialDelayString = "${corebank.consents.expiry.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.consents.expiry.lock-at-most-for}")
    void expireDueConsents() {
        jobMetrics.run(LOCK_NAME, () -> {
            ExpireConsentsService.ExpiryRun run = service.expireDue(properties.batchSize());
            if (run.expired() > 0 || run.changedMeanwhile() > 0) {
                LOG.info("Consent expiry finished: {} expired, {} changed meanwhile", run.expired(),
                        run.changedMeanwhile());
            }
        });
    }
}
