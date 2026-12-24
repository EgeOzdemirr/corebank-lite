package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One run of a control, on record for good. */
public record ControlRun(UUID id, ControlDefinition control, Instant startedAt, Instant finishedAt,
                         ControlResult result) {

    public ControlRun {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(result, "result");
        if (finishedAt.isBefore(startedAt)) {
            throw new IllegalArgumentException("a run does not end before it starts");
        }
    }

    public ControlOutcome outcome() {
        return result.outcome();
    }
}
