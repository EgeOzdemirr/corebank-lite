package io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.transfer.application.ExpireOverdueApprovalsService;
import io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring.ScheduledJobMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the approval expiry shortly after midnight of the business zone, on one instance only. A run that was missed
 * (every instance down) is caught up by the next one: it expires everything older than today.
 */
@Component
public class ApprovalExpiryJob {

    static final String LOCK_NAME = "approval-expiry";

    private static final Logger LOG = LoggerFactory.getLogger(ApprovalExpiryJob.class);

    private final ExpireOverdueApprovalsService service;
    private final ApprovalExpiryProperties properties;
    private final ScheduledJobMetrics jobMetrics;

    ApprovalExpiryJob(ExpireOverdueApprovalsService service, ApprovalExpiryProperties properties,
                      ScheduledJobMetrics jobMetrics) {
        this.service = service;
        this.properties = properties;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    /**
     * {@code lockAtLeastFor} keeps the lock past a fast run, so an instance whose clock is a little behind does not
     * start the same daily run again right after it.
     */
    @Scheduled(cron = "${corebank.transfer.jobs.approval-expiry.cron}",
            zone = "${corebank.transfer.policy.business-zone}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.transfer.jobs.approval-expiry.lock-at-most-for}",
            lockAtLeastFor = "${corebank.transfer.jobs.approval-expiry.lock-at-least-for}")
    public void expireOverdueApprovals() {
        jobMetrics.run(LOCK_NAME, () -> {
            int expired = service.expireOverdueApprovals(properties.batchSize());
            LOG.info("Approval expiry finished: {} transfer(s) expired", expired);
        });
    }
}
