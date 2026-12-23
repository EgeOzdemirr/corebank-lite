package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import io.github.egeozdemirr.corebank.aml.application.ClosureBacklog;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;

/**
 * How long the oldest proposed closure has waited for a supervisor, next to the limit its alarm compares it with
 * (ADR-0018, ADR-0032). Read from the database at every scrape, so a restart changes nothing.
 */
final class CaseworkMetrics {

    static final String OLDEST_AWAITING_APPROVAL = "aml.cases.awaiting.approval.oldest.age";
    static final String APPROVAL_ALERT_AFTER = "aml.cases.awaiting.approval.alert.after";
    private static final String SECONDS = "seconds";

    private final ClosureBacklog backlog;
    private final Clock clock;

    CaseworkMetrics(ClosureBacklog backlog, Clock clock, Duration alertAfter, MeterRegistry meters) {
        this.backlog = backlog;
        this.clock = clock;
        Gauge.builder(OLDEST_AWAITING_APPROVAL, this, CaseworkMetrics::oldestWaitSeconds)
                .description("How long the oldest proposed closure has waited for a supervisor; zero if none waits")
                .baseUnit(SECONDS)
                .register(meters);
        long alertAfterSeconds = alertAfter.toSeconds();
        Gauge.builder(APPROVAL_ALERT_AFTER, () -> alertAfterSeconds)
                .description("How long a proposed closure may wait for a supervisor before the alarm fires")
                .baseUnit(SECONDS)
                .register(meters);
    }

    private long oldestWaitSeconds() {
        return backlog.oldestProposal().map(proposed -> Duration.between(proposed, clock.instant()).toSeconds())
                .orElse(0L);
    }
}
