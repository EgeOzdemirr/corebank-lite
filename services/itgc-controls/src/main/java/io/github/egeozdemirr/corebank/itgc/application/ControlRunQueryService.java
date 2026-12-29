package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.acceptance.RiskAcceptances;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditTrailState;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the reviewer and auditors read about the controls. */
@Service
@Transactional(readOnly = true)
public class ControlRunQueryService {

    private final ControlRuns runs;
    private final RiskAcceptances acceptances;
    private final Clock clock;

    public ControlRunQueryService(ControlRuns runs, RiskAcceptances acceptances, Clock clock) {
        this.runs = runs;
        this.acceptances = acceptances;
        this.clock = clock;
    }

    /** The latest runs, newest first, of one control or, with {@code null}, of all. */
    public List<ControlRunSummary> latest(ControlId control, int limit) {
        return runs.latest(control, limit);
    }

    public ControlRun get(UUID id) {
        return runs.find(id).orElseThrow(() -> new ControlRunNotFoundException(id));
    }

    public List<TrackedFinding> trackedFindings() {
        return runs.trackedFindings(acceptances.idsInForceOn(LocalDate.now(clock)));
    }

    /** How many findings of the audit period are in each state, by control; what there is none of is missing here. */
    public Map<FindingState, Map<ControlId, Long>> countFindings() {
        return trackedFindings().stream().filter(finding -> !finding.beforePeriod())
                .collect(Collectors.groupingBy(TrackedFinding::state,
                        Collectors.groupingBy(TrackedFinding::control, Collectors.counting())));
    }

    /** The control's latest run; empty if it never ran. */
    public Optional<ControlRunSummary> latestOf(ControlId control) {
        return runs.latest(control, 1).stream().findFirst();
    }

    /** What the latest run of ITGC-OPS-02 says about the audit trail; empty if it never ran. */
    public Optional<AuditTrailState> auditTrail() {
        return latestOf(AuditTrailControl.ID).map(ControlRunSummary::id).flatMap(runs::find).map(AuditTrailState::of);
    }
}
