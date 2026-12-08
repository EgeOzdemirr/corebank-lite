package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.PageQuery;
import io.github.egeozdemirr.corebank.transfer.application.PageResult;
import io.github.egeozdemirr.corebank.transfer.application.TransferListFilter;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;

/** Lists transfers newest first (latest request first, ties by id). */
public interface TransferListing {

    PageResult<Transfer> list(TransferListFilter filter, PageQuery page);
}
