package io.github.egeozdemirr.corebank.account.api;

import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunSummary;
import java.time.Instant;
import java.util.UUID;

/** A reconciliation run without its individual differences (ADR-0023). */
public record ReconciliationRunSummaryResponse(UUID runId, Instant startedAt, Instant finishedAt, String actor,
                                               long accountsChecked, long postingsChecked, boolean balanced,
                                               ImbalanceCountsResponse imbalanceCounts) {

    static ReconciliationRunSummaryResponse from(ReconciliationRunSummary run) {
        return new ReconciliationRunSummaryResponse(run.id().value(), run.startedAt(), run.finishedAt(), run.actor(),
                run.accountsChecked(), run.postingsChecked(), run.balanced(),
                ImbalanceCountsResponse.from(run.imbalances()));
    }
}
