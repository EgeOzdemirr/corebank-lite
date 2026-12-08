package io.github.egeozdemirr.corebank.account.domain.reconciliation;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A finished reconciliation run: when it ran, who ran it and what it found (ADR-0023). A run is recorded once, when it
 * is finished, and never changed afterwards; a run that did not finish leaves no record.
 *
 * @param actor the system actor that ran it, for example {@code system:reconciliation} (ADR-0008)
 */
public record ReconciliationRun(ReconciliationRunId id, Instant startedAt, Instant finishedAt, String actor,
                                ReconciliationFindings findings) {

    public ReconciliationRun {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(finishedAt, "finishedAt");
        Objects.requireNonNull(findings, "findings");
        if (actor == null || actor.isBlank()) {
            throw new IllegalArgumentException("A reconciliation run needs an actor");
        }
        if (finishedAt.isBefore(startedAt)) {
            throw new IllegalArgumentException("A reconciliation run cannot finish before it starts");
        }
    }

    public List<Imbalance> imbalances() {
        return findings.imbalances();
    }

    public boolean balanced() {
        return findings.imbalances().isEmpty();
    }

    public ReconciliationRunSummary summary() {
        return new ReconciliationRunSummary(id, startedAt, finishedAt, actor, findings.accountsChecked(),
                findings.postingsChecked(), ImbalanceCounts.of(findings.imbalances()));
    }
}
