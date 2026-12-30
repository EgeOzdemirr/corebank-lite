package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import io.github.egeozdemirr.corebank.aml.application.ClosureBacklog;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * The proposed closures that wait for a supervisor (ADR-0018, ADR-0032): how long the oldest has waited, next to the
 * limit its alarm compares it with, and how many wait, those over that limit apart. Read from the database at every
 * scrape, so a restart changes nothing.
 */
final class CaseworkMetrics {

    static final String OLDEST_AWAITING_APPROVAL = "aml.cases.awaiting.approval.oldest.age";
    static final String APPROVAL_ALERT_AFTER = "aml.cases.awaiting.approval.alert.after";
    static final String AWAITING_APPROVAL = "aml.cases.awaiting.approval";
    static final String WAITING_TAG = "waiting";
    static final String WITHIN_LIMIT = "within_limit";
    static final String OVER_LIMIT = "over_limit";
    private static final String SECONDS = "seconds";

    private final ClosureBacklog backlog;
    private final Clock clock;
    private final Duration alertAfter;

    CaseworkMetrics(ClosureBacklog backlog, Clock clock, Duration alertAfter, MeterRegistry meters) {
        this.backlog = backlog;
        this.clock = clock;
        this.alertAfter = alertAfter;
        Gauge.builder(OLDEST_AWAITING_APPROVAL, this, CaseworkMetrics::oldestWaitSeconds)
                .description("How long the oldest proposed closure has waited for a supervisor; zero if none waits")
                .baseUnit(SECONDS)
                .register(meters);
        Gauge.builder(APPROVAL_ALERT_AFTER, alertAfter::toSeconds)
                .description("How long a proposed closure may wait for a supervisor before the alarm fires")
                .baseUnit(SECONDS)
                .register(meters);
        count(WITHIN_LIMIT, false, meters);
        count(OVER_LIMIT, true, meters);
    }

    private void count(String waiting, boolean overLimit, MeterRegistry meters) {
        Gauge.builder(AWAITING_APPROVAL, this, metrics -> metrics.countWaiting(overLimit))
                .description("Proposed closures that wait for a supervisor, by whether they waited longer than allowed")
                .tag(WAITING_TAG, waiting)
                .register(meters);
    }

    private long countWaiting(boolean overLimit) {
        return backlog.proposals().stream().filter(proposed -> isOverLimit(proposed) == overLimit).count();
    }

    private boolean isOverLimit(Instant proposed) {
        return waitSince(proposed).compareTo(alertAfter) > 0;
    }

    private long oldestWaitSeconds() {
        return backlog.proposals().stream().findFirst().map(this::waitSince).orElse(Duration.ZERO).toSeconds();
    }

    private Duration waitSince(Instant proposed) {
        return Duration.between(proposed, clock.instant());
    }
}
