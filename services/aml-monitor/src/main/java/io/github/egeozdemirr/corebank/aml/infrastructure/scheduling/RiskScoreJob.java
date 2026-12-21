package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.aml.application.CalculateRiskScoresService;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Customers' risk scores (ADR-0028, K20), on one instance at a time: every customer with alerts is scored again as of
 * the run's start, each in a transaction of its own: a run that fails part of the way leaves the scores it stored, and
 * the next run calculates every score again. Its staleness alarm (CorebankJobStale) shows a stopped job.
 */
@Component
class RiskScoreJob {

    static final String LOCK_NAME = "aml-risk-score";

    private static final Logger LOG = LoggerFactory.getLogger(RiskScoreJob.class);

    private final CalculateRiskScoresService riskScores;
    private final ScheduledJobMetrics jobMetrics;
    private final Clock clock;

    RiskScoreJob(CalculateRiskScoresService riskScores, ScheduledJobMetrics jobMetrics, Clock clock) {
        this.riskScores = riskScores;
        this.jobMetrics = jobMetrics;
        this.clock = clock;
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.risk-score.interval}",
            initialDelayString = "${corebank.aml.risk-score.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.aml.risk-score.lock-at-most-for}")
    void run() {
        jobMetrics.run(LOCK_NAME, () -> {
            Instant asOf = clock.instant();
            List<CustomerId> customers = riskScores.customersWithAlerts();
            customers.forEach(customer -> riskScores.calculate(customer, asOf));
            if (!customers.isEmpty()) {
                LOG.info("Risk scores calculated: {} customers as of {}", customers.size(), asOf);
            }
        });
    }
}
