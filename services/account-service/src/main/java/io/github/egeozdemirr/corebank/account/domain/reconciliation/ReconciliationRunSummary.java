package io.github.egeozdemirr.corebank.account.domain.reconciliation;

import java.time.Instant;
import java.util.Objects;

/** A run without its individual imbalances: what a list of runs and the metric need (ADR-0023). */
public record ReconciliationRunSummary(ReconciliationRunId id, Instant startedAt, Instant finishedAt, String actor,
                                       long accountsChecked, long postingsChecked, ImbalanceCounts imbalances) {

    public ReconciliationRunSummary {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(finishedAt, "finishedAt");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(imbalances, "imbalances");
    }

    public boolean balanced() {
        return imbalances.total() == 0;
    }
}
