package io.github.egeozdemirr.corebank.account.api;

import io.github.egeozdemirr.corebank.account.domain.reconciliation.ImbalanceCounts;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A reconciliation run with every difference it found, in the order the run listed them (ADR-0023). */
public record ReconciliationRunResponse(UUID runId, Instant startedAt, Instant finishedAt, String actor,
                                        long accountsChecked, long postingsChecked, boolean balanced,
                                        ImbalanceCountsResponse imbalanceCounts,
                                        List<ImbalanceResponse> imbalances) {

    public ReconciliationRunResponse {
        imbalances = List.copyOf(imbalances);
    }

    static ReconciliationRunResponse from(ReconciliationRun run) {
        return new ReconciliationRunResponse(run.id().value(), run.startedAt(), run.finishedAt(), run.actor(),
                run.findings().accountsChecked(), run.findings().postingsChecked(), run.balanced(),
                ImbalanceCountsResponse.from(ImbalanceCounts.of(run.imbalances())),
                run.imbalances().stream().map(ImbalanceResponse::from).toList());
    }
}
