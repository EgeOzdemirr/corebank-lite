package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.aml.application.RescreenHoldersService;
import io.github.egeozdemirr.corebank.aml.application.RescreenHoldersService.Batch;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Screens every account holder again when a list or R05's version changed (ADR-0031, K7), on one instance at a time. A
 * run without a change finds only the holders stored since the last one. Its staleness alarm (CorebankJobStale) shows a
 * stopped job; {@code aml_sanctions_holders_rescreened_total} and {@code aml_sanctions_rescreening_matches_total} count
 * what it did, the matches that raised no alert because they had one included.
 */
@Component
class RescreeningJob {

    static final String LOCK_NAME = "aml-rescreening";
    static final String HOLDERS = "aml.sanctions.holders.rescreened";
    static final String MATCHES = "aml.sanctions.rescreening.matches";
    static final String OUTCOME = "outcome";

    private static final Logger LOG = LoggerFactory.getLogger(RescreeningJob.class);

    private final RescreenHoldersService rescreening;
    private final RescreeningProperties properties;
    private final ScheduledJobMetrics jobMetrics;
    private final Clock clock;
    private final Counter holders;
    private final Counter raised;
    private final Counter known;

    RescreeningJob(RescreenHoldersService rescreening, RescreeningProperties properties,
                   ScheduledJobMetrics jobMetrics, Clock clock, MeterRegistry meters) {
        this.rescreening = rescreening;
        this.properties = properties;
        this.jobMetrics = jobMetrics;
        this.clock = clock;
        holders = Counter.builder(HOLDERS).description("Account holders compared with the lists again")
                .register(meters);
        raised = matches(meters, "raised");
        known = matches(meters, "known");
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.rescreening.interval}",
            initialDelayString = "${corebank.aml.rescreening.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.aml.rescreening.lock-at-most-for}")
    void run() {
        jobMetrics.run(LOCK_NAME, () -> {
            Instant recordedBefore = clock.instant().minus(properties.settleTime());
            Batch total = Batch.NONE;
            Batch batch;
            do {
                batch = rescreening.rescreen(recordedBefore, properties.batchSize());
                count(batch);
                total = total.plus(batch);
            } while (batch.holders() == properties.batchSize());
            if (total.holders() > 0) {
                LOG.info("Sanctions re-screening finished: {} account holders, {} new matches raised, {} known",
                        total.holders(), total.raised(), total.known());
            }
        });
    }

    private void count(Batch batch) {
        holders.increment(batch.holders());
        raised.increment(batch.raised());
        known.increment(batch.known());
    }

    private static Counter matches(MeterRegistry meters, String outcome) {
        return Counter.builder(MATCHES).tag(OUTCOME, outcome)
                .description("Matches a re-screening found: raised as alerts, or known from an earlier alert")
                .register(meters);
    }
}
