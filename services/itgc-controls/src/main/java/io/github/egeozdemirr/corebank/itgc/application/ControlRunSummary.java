package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.time.Instant;
import java.util.UUID;

/** A run without what it tested; the reason is {@code null} unless the source was unavailable. */
public record ControlRunSummary(UUID id, ControlDefinition control, ControlOutcome outcome,
                                UnavailableReason unavailableReason, int populationSize, int findingCount,
                                int acceptedFindingCount, Instant startedAt, Instant finishedAt) {
}
