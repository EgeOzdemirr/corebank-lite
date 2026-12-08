package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.PageQuery;
import io.github.egeozdemirr.corebank.transfer.application.PageResult;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import java.util.Optional;

/** Lists reversals newest first (latest request first, ties by id). */
public interface ReversalListing {

    /** Every reversal, or only those in the given status. */
    PageResult<TransferReversal> list(Optional<ReversalStatus> status, PageQuery page);
}
