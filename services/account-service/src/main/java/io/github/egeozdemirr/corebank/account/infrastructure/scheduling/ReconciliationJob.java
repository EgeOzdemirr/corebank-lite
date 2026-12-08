package io.github.egeozdemirr.corebank.account.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.account.application.RunReconciliationService;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ImbalanceCounts;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import io.github.egeozdemirr.corebank.account.infrastructure.monitoring.ScheduledJobMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the reconciliation every night in the business zone, on one instance only (ADR-0008, ADR-0023). A run that finds
 * imbalances still succeeds as a job: the finding is its result, reported by its own metric and alarm, and the run's
 * record names every difference. Only a run that could not finish counts as a failed job.
 */
@Component
public class ReconciliationJob {

    static final String JOB_NAME = "reconciliation";

    private static final Logger LOG = LoggerFactory.getLogger(ReconciliationJob.class);

    private final RunReconciliationService service;
    private final ScheduledJobMetrics jobMetrics;

    ReconciliationJob(RunReconciliationService service, ScheduledJobMetrics jobMetrics) {
        this.service = service;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(JOB_NAME);
    }

    /**
     * {@code lockAtLeastFor} keeps the lock past a fast run, so an instance whose clock is a little behind does not
     * start the same nightly run again right after it.
     */
    @Scheduled(cron = "${corebank.reconciliation.cron}", zone = "${corebank.reconciliation.zone}")
    @SchedulerLock(name = JOB_NAME, lockAtMostFor = "${corebank.reconciliation.lock-at-most-for}",
            lockAtLeastFor = "${corebank.reconciliation.lock-at-least-for}")
    public void reconcile() {
        jobMetrics.run(JOB_NAME, this::reconcileAndReport);
    }

    /** Counts and ids only: the differences themselves are in the run's record (ADR-0023). */
    private void reconcileAndReport() {
        ReconciliationRun run = service.reconcile();
        if (run.balanced()) {
            LOG.info("Reconciliation balanced: runId={} accountsChecked={} postingsChecked={}", run.id(),
                    run.findings().accountsChecked(), run.findings().postingsChecked());
            return;
        }
        ImbalanceCounts counts = run.summary().imbalances();
        LOG.error("Reconciliation found imbalances: runId={} accountBalances={} currencyTotals={} postingTotals={}",
                run.id(), counts.accountBalances(), counts.currencyTotals(), counts.postingTotals());
    }
}
