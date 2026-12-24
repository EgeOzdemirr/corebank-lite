package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Stores a run and announces it together: no result without its trace in the audit chain, and none announced alone. */
@Service
public class ControlRunRecorder {

    private final ControlRuns runs;
    private final ControlRunEvents events;

    public ControlRunRecorder(ControlRuns runs, ControlRunEvents events) {
        this.runs = runs;
        this.events = events;
    }

    @Transactional
    public void record(ControlRun run) {
        runs.add(run);
        events.completed(run);
    }
}
