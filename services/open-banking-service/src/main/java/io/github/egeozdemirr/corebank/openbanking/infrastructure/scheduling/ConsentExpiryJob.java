package io.github.egeozdemirr.corebank.openbanking.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.github.egeozdemirr.corebank.openbanking.application.ConsentRecorder;
import io.github.egeozdemirr.corebank.openbanking.application.ExpireConsentsService;
import io.github.egeozdemirr.corebank.openbanking.application.ExpirePaymentsService;
import io.github.egeozdemirr.corebank.openbanking.application.ExpiryRun;
import io.github.egeozdemirr.corebank.openbanking.application.RecoverPaymentTransfersService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The open banking job, on one instance at a time (ADR-0008, ADR-0026), named {@code system:consent-expiry} in the
 * events it publishes. Each run closes the consents and the payments whose time is up ({@code ConsentClosed} and
 * {@code PaymentClosed} with reason {@code EXPIRED}), then asks transfer-service again about authorised payments
 * whose answer was lost. A missed run is caught up by the next: it handles everything due by then.
 */
@Component
class ConsentExpiryJob {

    static final String LOCK_NAME = ConsentRecorder.EXPIRY_JOB;

    private static final Logger LOG = LoggerFactory.getLogger(ConsentExpiryJob.class);

    private final ExpireConsentsService consents;
    private final ExpirePaymentsService payments;
    private final RecoverPaymentTransfersService recovery;
    private final ConsentExpiryProperties properties;
    private final ScheduledJobMetrics jobMetrics;

    ConsentExpiryJob(ExpireConsentsService consents, ExpirePaymentsService payments,
                     RecoverPaymentTransfersService recovery, ConsentExpiryProperties properties,
                     ScheduledJobMetrics jobMetrics) {
        this.consents = consents;
        this.payments = payments;
        this.recovery = recovery;
        this.properties = properties;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.consents.expiry.interval}",
            initialDelayString = "${corebank.consents.expiry.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.consents.expiry.lock-at-most-for}")
    void expireDueConsents() {
        jobMetrics.run(LOCK_NAME, () -> {
            ExpiryRun expiredConsents = consents.expireDue(properties.batchSize());
            ExpiryRun expiredPayments = payments.expireDue(properties.batchSize());
            RecoverPaymentTransfersService.RecoveryRun recovered = recovery.recover(properties.batchSize());
            logIfAnything("Consent", expiredConsents);
            logIfAnything("Payment", expiredPayments);
            if (recovered.answered() > 0 || recovered.stillUnknown() > 0) {
                LOG.info("Payment transfer recovery finished: {} answered, {} still unknown", recovered.answered(),
                        recovered.stillUnknown());
            }
        });
    }

    private static void logIfAnything(String kind, ExpiryRun run) {
        if (run.expired() > 0 || run.changedMeanwhile() > 0) {
            LOG.info("{} expiry finished: {} expired, {} changed meanwhile", kind, run.expired(),
                    run.changedMeanwhile());
        }
    }
}
