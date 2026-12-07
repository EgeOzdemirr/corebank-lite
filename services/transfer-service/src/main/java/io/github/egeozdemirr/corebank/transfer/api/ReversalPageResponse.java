package io.github.egeozdemirr.corebank.transfer.api;

import io.github.egeozdemirr.corebank.transfer.application.PageResult;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import java.util.List;

/** One page of reversals, newest first, and how many the whole list has. */
public record ReversalPageResponse(List<ReversalResponse> reversals, int page, int size, long totalReversals) {

    public ReversalPageResponse {
        reversals = List.copyOf(reversals);
    }

    static ReversalPageResponse from(PageResult<TransferReversal> result) {
        return new ReversalPageResponse(result.items().stream().map(ReversalResponse::from).toList(), result.page(),
                result.size(), result.totalItems());
    }
}
