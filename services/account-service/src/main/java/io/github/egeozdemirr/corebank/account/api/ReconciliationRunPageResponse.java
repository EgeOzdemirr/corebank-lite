package io.github.egeozdemirr.corebank.account.api;

import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunSummary;
import java.util.List;

/** One page of reconciliation runs, the one that finished last first. */
public record ReconciliationRunPageResponse(List<ReconciliationRunSummaryResponse> runs, int page, int size,
                                            long totalRuns) {

    public ReconciliationRunPageResponse {
        runs = List.copyOf(runs);
    }

    static ReconciliationRunPageResponse from(PageResult<ReconciliationRunSummary> result) {
        return new ReconciliationRunPageResponse(
                result.items().stream().map(ReconciliationRunSummaryResponse::from).toList(), result.page(),
                result.size(), result.totalItems());
    }
}
