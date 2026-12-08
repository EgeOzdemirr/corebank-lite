package io.github.egeozdemirr.corebank.transfer.api;

import io.github.egeozdemirr.corebank.transfer.application.PageResult;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import java.util.List;

/** One page of transfers, newest first, and how many the whole list has. */
public record TransferPageResponse(List<TransferResponse> transfers, int page, int size, long totalTransfers) {

    public TransferPageResponse {
        transfers = List.copyOf(transfers);
    }

    static TransferPageResponse from(PageResult<Transfer> result) {
        return new TransferPageResponse(result.items().stream().map(TransferResponse::from).toList(), result.page(),
                result.size(), result.totalItems());
    }
}
