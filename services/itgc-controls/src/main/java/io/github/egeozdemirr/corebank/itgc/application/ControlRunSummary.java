package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.Conclusion;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.time.Instant;
import java.util.UUID;

/**
 * A run without what it tested.
 *
 * @param period            the audit period it judged; {@code null} for a run from before there were periods
 * @param unavailableReason {@code null} unless the source was unavailable
 * @param counts            what the outcome rests on
 * @param beforePeriod      what the run saw from before the period
 */
public record ControlRunSummary(UUID id, ControlDefinition control, AuditPeriod period, ControlOutcome outcome,
                                UnavailableReason unavailableReason, RunCounts counts, RunCounts beforePeriod,
                                Instant startedAt, Instant finishedAt) {

    public Conclusion conclusion() {
        return Conclusion.of(outcome, unavailableReason, counts.population());
    }
}
