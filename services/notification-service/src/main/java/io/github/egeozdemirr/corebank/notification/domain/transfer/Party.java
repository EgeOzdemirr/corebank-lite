package io.github.egeozdemirr.corebank.notification.domain.transfer;

import java.util.Objects;

/** One side of a transfer as a notification needs it: the account and its IBAN, masked. No holder name. */
public record Party(AccountId accountId, MaskedIban iban) {

    public Party {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(iban, "iban");
    }
}
