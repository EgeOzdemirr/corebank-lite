package io.github.egeozdemirr.corebank.account.application.port;

import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;

/** Pages of accounts, newest first (by opening time, then id, so that the order is stable). */
public interface AccountListing {

    /** Every account, the bank's funding accounts included. */
    PageResult<Account> listAll(PageQuery pageQuery);

    PageResult<Account> listOwnedBy(CustomerId customerId, PageQuery pageQuery);
}
