package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.FindingState;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import java.time.Instant;
import java.util.List;

/** Findings across the controls' runs. */
record FindingListResponse(List<Tracked> findings) {

    static FindingListResponse from(List<TrackedFinding> findings) {
        return new FindingListResponse(findings.stream().map(Tracked::from).toList());
    }

    record Tracked(String controlId, String code, String subjectId, String subjectName, String matter,
                   FindingState state, boolean beforePeriod, String riskAcceptanceId, Instant firstFoundAt,
                   Instant lastFoundAt, Instant resolvedAt) {

        static Tracked from(TrackedFinding tracked) {
            return new Tracked(tracked.control().value(), tracked.finding().code(), tracked.finding().subject().id(),
                    tracked.finding().subject().name(), tracked.finding().matter(), tracked.state(),
                    tracked.beforePeriod(), tracked.riskAcceptanceId(), tracked.firstFoundAt(), tracked.lastFoundAt(),
                    tracked.resolvedAt());
        }
    }
}
