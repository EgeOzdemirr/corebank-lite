package io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.transfer.application.RecoverUnknownPostingsService;
import io.github.egeozdemirr.corebank.transfer.application.RecoverUnknownPostingsService.RecoveryRound;
import io.github.egeozdemirr.corebank.transfer.application.RecoverUnknownReversalsService;
import io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring.ScheduledJobMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retries postings with an unknown outcome every few seconds, on one instance at a time: a batch of transfers, then a
 * batch of reversals (ADR-0016). Two instances posting the same transfer or reversal would still be safe (the posting
 * id makes it idempotent), but would double the load on account-service.
 */
@Component
public class PostingRecoveryJob {

    static final String LOCK_NAME = "posting-recovery";

    /** Transfers and reversals; the lock must outlast a full batch of each (checked at startup). */
    static final int ROUNDS_PER_RUN = 2;

    private static final Logger LOG = LoggerFactory.getLogger(PostingRecoveryJob.class);

    private final RecoverUnknownPostingsService postings;
    private final RecoverUnknownReversalsService reversals;
    private final ScheduledJobMetrics jobMetrics;

    PostingRecoveryJob(RecoverUnknownPostingsService postings, RecoverUnknownReversalsService reversals,
                       ScheduledJobMetrics jobMetrics) {
        this.postings = postings;
        this.reversals = reversals;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.transfer.jobs.posting-recovery.fixed-delay}",
            initialDelayString = "${corebank.transfer.jobs.posting-recovery.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.transfer.jobs.posting-recovery.lock-at-most-for}")
    public void recoverDuePostings() {
        jobMetrics.run(LOCK_NAME, () -> {
            log("Posting recovery finished", postings.recoverDuePostings());
            log("Reversal recovery finished", reversals.recoverDueReversals());
        });
    }

    private static void log(String message, RecoveryRound round) {
        if (round.attempted() > 0) {
            LOG.info("{}: attempted={} settled={}", message, round.attempted(), round.settled());
        }
    }
}
