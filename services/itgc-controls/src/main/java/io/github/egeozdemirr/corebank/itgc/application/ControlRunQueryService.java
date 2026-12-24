package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the reviewer and auditors read about the controls. */
@Service
@Transactional(readOnly = true)
public class ControlRunQueryService {

    private final ControlRuns runs;

    public ControlRunQueryService(ControlRuns runs) {
        this.runs = runs;
    }

    /** The latest runs, newest first, of one control or, with {@code null}, of all. */
    public List<ControlRunSummary> latest(ControlId control, int limit) {
        return runs.latest(control, limit);
    }

    public ControlRun get(UUID id) {
        return runs.find(id).orElseThrow(() -> new ControlRunNotFoundException(id));
    }

    public List<TrackedFinding> trackedFindings() {
        return runs.trackedFindings();
    }
}
