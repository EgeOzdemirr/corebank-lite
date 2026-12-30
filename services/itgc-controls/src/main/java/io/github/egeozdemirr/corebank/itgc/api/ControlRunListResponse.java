package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.RunCounts;
import io.github.egeozdemirr.corebank.itgc.domain.control.Conclusion;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Runs without what they tested. The outcome and its counts are the audit period's, what happened before it is counted
 * apart; the accepted findings are among the findings. {@code verdictOnEmptyPopulation} marks a run that said EFFECTIVE
 * although it had tested nothing, from before that was no verdict.
 */
record ControlRunListResponse(List<Run> runs) {

    static ControlRunListResponse from(List<ControlRunSummary> summaries) {
        return new ControlRunListResponse(summaries.stream().map(Run::from).toList());
    }

    record Run(UUID id, String controlId, int controlVersion, String basis, JudgedPeriod period, ControlOutcome outcome,
               UnavailableReason unavailableReason, boolean verdictOnEmptyPopulation,
               int populationSize, int findingCount, int acceptedFindingCount, EarlierCounts beforePeriod,
               Instant startedAt, Instant finishedAt) {

        static Run from(ControlRunSummary run) {
            return new Run(run.id(), run.control().id().value(), run.control().version(), run.control().basis(),
                    JudgedPeriod.from(run.period()), run.outcome(), run.unavailableReason(),
                    run.conclusion() == Conclusion.VERDICT_ON_NOTHING, run.counts().population(),
                    run.counts().findings(), run.counts().acceptedFindings(),
                    EarlierCounts.from(run.beforePeriod()), run.startedAt(), run.finishedAt());
        }
    }

    record EarlierCounts(int populationSize, int findingCount, int acceptedFindingCount) {

        static EarlierCounts from(RunCounts earlier) {
            return new EarlierCounts(earlier.population(), earlier.findings(), earlier.acceptedFindings());
        }
    }
}
