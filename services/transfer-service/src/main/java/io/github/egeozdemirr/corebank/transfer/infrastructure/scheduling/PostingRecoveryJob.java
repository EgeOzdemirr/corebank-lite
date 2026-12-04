package io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.transfer.application.RecoverUnknownPostingsService;
import io.github.egeozdemirr.corebank.transfer.application.RecoverUnknownPostingsService.RecoveryRound;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retries postings with an unknown outcome every few seconds, on one instance at a time. Two instances posting the
 * same transfer would still be safe (the posting id makes it idempotent), but would double the load on
 * account-service.
 */
@Component
public class PostingRecoveryJob {

    static final String LOCK_NAME = "posting-recovery";

    private static final Logger LOG = LoggerFactory.getLogger(PostingRecoveryJob.class);

    private final RecoverUnknownPostingsService service;

    PostingRecoveryJob(RecoverUnknownPostingsService service) {
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${corebank.transfer.jobs.posting-recovery.fixed-delay}",
            initialDelayString = "${corebank.transfer.jobs.posting-recovery.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.transfer.jobs.posting-recovery.lock-at-most-for}")
    public void recoverDuePostings() {
        RecoveryRound round = service.recoverDuePostings();
        if (round.attempted() > 0) {
            LOG.info("Posting recovery finished: attempted={} settled={}", round.attempted(), round.settled());
        }
    }
}
