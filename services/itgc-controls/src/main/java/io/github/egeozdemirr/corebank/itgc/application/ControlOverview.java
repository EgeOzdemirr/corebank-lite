package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.Continuity;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Every control in operation, with its latest run and how regularly it ran in the audit period. */
public record ControlOverview(AuditPeriod period, Duration expectedInterval, List<Line> controls) {

    public ControlOverview {
        controls = List.copyOf(controls);
    }

    /** Both are empty for a control that has never run. */
    public record Line(ControlSummary control, Optional<ControlRunSummary> latestRun,
                       Optional<Continuity> continuity) {
    }
}
