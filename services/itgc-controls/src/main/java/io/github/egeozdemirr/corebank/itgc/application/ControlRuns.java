package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Every run of every control; append-only. */
public interface ControlRuns {

    void add(ControlRun run);

    Optional<ControlRun> find(UUID id);

    /** The latest runs, newest first, of one control or, with {@code null}, of all. */
    List<ControlRunSummary> latest(ControlId control, int limit);

    /** Every run of every control that ended then or later, the earliest first. */
    List<ControlRunSummary> finishedSince(Instant start);

    /** The control's latest run that could read its source, if it ended then or later. */
    Optional<ControlRun> latestConcluded(ControlId control, Instant start);

    /**
     * Every finding ever made, followed from run to run until it was resolved, the open ones first and those from
     * before the audit period last.
     *
     * @param acceptancesInForce the acceptances that count today; what another one covered is open again
     */
    List<TrackedFinding> trackedFindings(Set<String> acceptancesInForce);
}
