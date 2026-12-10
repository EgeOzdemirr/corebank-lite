package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import java.util.Objects;

/** An account's current balance, read from account-service at the moment of asking. */
public record AccountBalance(AccountId accountId, Amount balance) {

    public AccountBalance {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(balance, "balance");
    }
}
