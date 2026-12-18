package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.aml.application.KeepAlertPartiesService;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.infrastructure.party.PartyHoldProperties;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import java.util.List;
import java.util.function.IntUnaryOperator;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The parties' hold (ADR-0030), on one instance at a time: keeps the held parties of transfers alerts name, marks the
 * alerted transfers whose parties can no longer come, then releases every held row older than the hold. A missed run
 * is caught up by the next. Its staleness alarm (CorebankJobStale) and {@code aml_parties_overdue} show a stopped job.
 */
@Component
class PartyHoldJob {

    static final String LOCK_NAME = "aml-party-hold";

    private static final Logger LOG = LoggerFactory.getLogger(PartyHoldJob.class);

    private final KeepAlertPartiesService hold;
    private final PartyHoldProperties properties;
    private final PersonalDataMetrics metrics;
    private final ScheduledJobMetrics jobMetrics;

    PartyHoldJob(KeepAlertPartiesService hold, PartyHoldProperties properties, PersonalDataMetrics metrics,
                 ScheduledJobMetrics jobMetrics) {
        this.hold = hold;
        this.properties = properties;
        this.metrics = metrics;
        this.jobMetrics = jobMetrics;
        jobMetrics.requireMonitored(LOCK_NAME);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.parties.interval}",
            initialDelayString = "${corebank.aml.parties.initial-delay}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${corebank.aml.parties.lock-at-most-for}")
    void run() {
        jobMetrics.run(LOCK_NAME, () -> {
            int kept = inBatches(hold::keepAlerted);
            int unavailable = inBatches(this::markUnavailable);
            int released = inBatches(hold::releaseExpired);
            metrics.kept(kept);
            metrics.unavailable(unavailable);
            metrics.released(released);
            if (kept > 0 || unavailable > 0 || released > 0) {
                LOG.info("Party hold finished: {} kept, {} unavailable, {} released", kept, unavailable, released);
            }
        });
    }

    /** Each one is logged by id: an alert whose parties are lost must be found. */
    private int markUnavailable(int batchSize) {
        List<TransferId> missing = hold.markUnavailable(batchSize);
        missing.forEach(transfer -> LOG.warn("Parties of an alerted transfer were gone before they could be kept: "
                + "transferId={}", transfer.value()));
        return missing.size();
    }

    /** Every step makes progress, so a full batch means there may be more. */
    private int inBatches(IntUnaryOperator step) {
        int total = 0;
        int done;
        do {
            done = step.applyAsInt(properties.batchSize());
            total += done;
        } while (done == properties.batchSize());
        return total;
    }
}
