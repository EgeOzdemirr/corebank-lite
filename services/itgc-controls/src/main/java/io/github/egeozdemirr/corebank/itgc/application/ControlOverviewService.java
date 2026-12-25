package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.Continuity;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Answers an auditor's first question: which controls are there, and did each run throughout the period. */
@Service
@Transactional(readOnly = true)
public class ControlOverviewService {

    private final List<ItgcControl> controls;
    private final ControlRuns runs;
    private final RunHistory history;
    private final AuditPeriod period;
    private final RunSchedule schedule;
    private final Clock clock;

    public ControlOverviewService(List<ItgcControl> controls, ControlRuns runs, RunHistory history,
                                  AuditPeriod period, RunSchedule schedule, Clock clock) {
        this.controls = controls.stream()
                .sorted(Comparator.comparing((ItgcControl control) -> control.definition().id().value())).toList();
        this.runs = runs;
        this.history = history;
        this.period = period;
        this.schedule = schedule;
        this.clock = clock;
    }

    public ControlOverview overview() {
        Instant now = clock.instant();
        return new ControlOverview(period, schedule.interval(),
                controls.stream().map(control -> line(control, now)).toList());
    }

    private ControlOverview.Line line(ItgcControl control, Instant now) {
        ControlId id = control.definition().id();
        return new ControlOverview.Line(new ControlSummary(control.definition(), control.title()),
                runs.latest(id, 1).stream().findFirst(),
                Continuity.of(history.of(id), period.startsAt(), now, schedule.interval()));
    }
}
