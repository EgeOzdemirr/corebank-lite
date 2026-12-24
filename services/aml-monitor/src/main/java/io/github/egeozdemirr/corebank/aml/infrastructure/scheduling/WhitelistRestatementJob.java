package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.aml.application.PublishedWhitelist;
import io.github.egeozdemirr.corebank.aml.application.RestateWhitelistService;
import io.github.egeozdemirr.corebank.aml.application.RestateWhitelistService.Outcome;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the whitelist topic equal to the database (ADR-0031), on one instance at a time: soon after the start and then
 * at an interval it announces again what the topic lost. {@code aml_whitelist_entries_missing} and
 * {@code aml_whitelist_entries_unfounded} say what the last run found; a value that stays above zero means that what
 * is announced does not arrive, or that the topic approves what the database never held.
 */
@Component
class WhitelistRestatementJob {

    static final String LOCK_NAME = "aml-whitelist-restatement";
    static final String MISSING = "aml.whitelist.entries.missing";
    static final String UNFOUNDED = "aml.whitelist.entries.unfounded";

    private static final Logger LOG = LoggerFactory.getLogger(WhitelistRestatementJob.class);

    private final PublishedWhitelist published;
    private final RestateWhitelistService restatement;
    private final WhitelistRestatementProperties properties;
    private final ScheduledJobMetrics jobMetrics;
    private final Clock clock;
    private final AtomicInteger missing = new AtomicInteger();
    private final AtomicInteger unfounded = new AtomicInteger();

    WhitelistRestatementJob(PublishedWhitelist published, RestateWhitelistService restatement,
                            WhitelistRestatementProperties properties, ScheduledJobMetrics jobMetrics, Clock clock,
                            MeterRegistry meters) {
        this.published = published;
        this.restatement = restatement;
        this.properties = properties;
        this.jobMetrics = jobMetrics;
        this.clock = clock;
        Gauge.builder(MISSING, missing, AtomicInteger::get)
                .description("Whitelist approvals in force that the whitelist topic lacked at the last comparison")
                .register(meters);
        Gauge.builder(UNFOUNDED, unfounded, AtomicInteger::get)
                .description("Approvals the whitelist topic held at the last comparison without a decision behind them")
                .register(meters);
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.whitelist-restatement.interval}",
            initialDelayString = "${corebank.aml.whitelist-restatement.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.aml.whitelist-restatement.lock-at-most-for}")
    void run() {
        jobMetrics.run(LOCK_NAME, () -> {
            Instant changedBefore = clock.instant().minus(properties.settleTime());
            Set<WhitelistEntryId> approvals = published.approvals();
            Outcome outcome = restatement.restate(approvals, changedBefore);
            missing.set(outcome.missing());
            unfounded.set(outcome.unfounded());
            report(outcome);
        });
    }

    private static void report(Outcome outcome) {
        if (outcome.missing() > 0 || outcome.revoked() > 0) {
            LOG.warn("The whitelist topic differed from the database: {} approvals in force and {} revocations are "
                    + "announced again", outcome.missing(), outcome.revoked());
        }
        if (outcome.unknown() > 0) {
            LOG.error("The whitelist topic approves {} entries the database does not hold; their matches raise no "
                    + "alerts (ADR-0031)", outcome.unknown());
        }
    }
}
