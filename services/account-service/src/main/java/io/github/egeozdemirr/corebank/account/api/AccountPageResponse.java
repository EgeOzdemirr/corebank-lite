package io.github.egeozdemirr.corebank.account.api;

import io.github.egeozdemirr.corebank.account.application.AccountDetails;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import java.util.List;

/** One page of accounts, newest first; like a single account, never a TCKN. */
public record AccountPageResponse(List<AccountResponse> accounts, int page, int size, long totalAccounts) {

    public AccountPageResponse {
        accounts = List.copyOf(accounts);
    }

    static AccountPageResponse from(PageResult<AccountDetails> result) {
        return new AccountPageResponse(result.items().stream().map(AccountResponse::from).toList(), result.page(),
                result.size(), result.totalItems());
    }
}
