package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.ControlOverview;
import io.github.egeozdemirr.corebank.itgc.domain.control.Continuity;
import io.github.egeozdemirr.corebank.itgc.domain.control.Pause;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Every control with its latest run and its continuity in the audit period; both {@code null} before its first run. */
record ControlOverviewResponse(JudgedPeriod period, List<Control> controls) {

    static ControlOverviewResponse from(ControlOverview overview) {
        return new ControlOverviewResponse(JudgedPeriod.from(overview.period()), overview.controls().stream()
                .map(line -> Control.from(line, overview.expectedInterval())).toList());
    }

    record Control(String controlId, String title, int controlVersion, String basis, long expectedIntervalSeconds,
                   ControlRunListResponse.Run latestRun, Regularity continuity) {

        static Control from(ControlOverview.Line line, Duration expectedInterval) {
            return new Control(line.control().definition().id().value(), line.control().title(),
                    line.control().definition().version(), line.control().definition().basis(),
                    expectedInterval.toSeconds(),
                    line.latestRun().map(ControlRunListResponse.Run::from).orElse(null),
                    line.continuity().map(Regularity::from).orElse(null));
        }
    }

    /**
     * {@code observedFrom}: the period's start, or the control's first run if that came later. The runs with nothing to
     * test are among those without a verdict; the verdicts on an empty population are not.
     */
    record Regularity(Instant observedFrom, int runs, int runsWithoutVerdict, int runsWithNothingToTest,
                      int verdictsOnEmptyPopulation, long missedRuns, Gap longestPause, Gap longestWithoutVerdict) {

        static Regularity from(Continuity continuity) {
            return new Regularity(continuity.observedFrom(), continuity.runs(), continuity.runsWithoutVerdict(),
                    continuity.runsWithNothingToTest(), continuity.verdictsOnNothing(),
                    continuity.missedRuns(), Gap.from(continuity.longestPause()),
                    Gap.from(continuity.longestWithoutVerdict()));
        }
    }

    record Gap(Instant from, Instant to, long seconds) {

        static Gap from(Pause pause) {
            return new Gap(pause.from(), pause.to(), pause.length().toSeconds());
        }
    }
}
