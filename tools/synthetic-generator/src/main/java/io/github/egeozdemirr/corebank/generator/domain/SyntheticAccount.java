package io.github.egeozdemirr.corebank.generator.domain;

import java.time.Instant;
import java.util.Currency;
import java.util.Objects;

/**
 * An account of the synthetic bank, with its holder. The name is synthetic (Datafaker, Turkish locale) and is left out
 * of {@link #toString()} all the same.
 */
public record SyntheticAccount(AccountId accountId, CustomerId customerId, UserId holder, Iban iban,
                               String holderName, Currency currency, Instant openedAt) {

    public SyntheticAccount {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(holder, "holder");
        Objects.requireNonNull(iban, "iban");
        Objects.requireNonNull(holderName, "holderName");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(openedAt, "openedAt");
    }

    @Override
    public String toString() {
        return "SyntheticAccount[" + accountId + "]";
    }
}
