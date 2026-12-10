package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.AccountBalance;
import java.util.UUID;

public record AccountBalanceResponse(UUID accountId, AmountResponse balance) {

    static AccountBalanceResponse from(AccountBalance balance) {
        return new AccountBalanceResponse(balance.accountId().value(), AmountResponse.from(balance.balance()));
    }
}
