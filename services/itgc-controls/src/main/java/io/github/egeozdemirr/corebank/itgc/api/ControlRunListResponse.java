package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Runs without what they tested; the accepted findings are among the findings. */
record ControlRunListResponse(List<Run> runs) {

    static ControlRunListResponse from(List<ControlRunSummary> summaries) {
        return new ControlRunListResponse(summaries.stream().map(Run::from).toList());
    }

    record Run(UUID id, String controlId, int controlVersion, String basis, ControlOutcome outcome,
               UnavailableReason unavailableReason, int populationSize, int findingCount,
               int acceptedFindingCount, Instant startedAt, Instant finishedAt) {

        static Run from(ControlRunSummary run) {
            return new Run(run.id(), run.control().id().value(), run.control().version(), run.control().basis(),
                    run.outcome(), run.unavailableReason(), run.populationSize(), run.findingCount(),
                    run.acceptedFindingCount(), run.startedAt(), run.finishedAt());
        }
    }
}
