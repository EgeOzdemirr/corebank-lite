package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One run of a control, on record for good.
 *
 * @param period the audit period it judged; empty for a run from before there were periods
 */
public record ControlRun(UUID id, ControlDefinition control, Optional<AuditPeriod> period, Instant startedAt,
                         Instant finishedAt, ControlResult result) {

    public ControlRun {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(result, "result");
        if (finishedAt.isBefore(startedAt)) {
            throw new IllegalArgumentException("a run does not end before it starts");
        }
    }

    public ControlOutcome outcome() {
        return result.outcome();
    }

    public Conclusion conclusion() {
        return Conclusion.of(outcome(), result.unavailableReason().orElse(null), result.testedItems());
    }
}
