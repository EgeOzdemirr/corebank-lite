package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import java.util.Currency;
import java.util.Objects;

/**
 * What account-service says about an account at the moment of asking: whose it is, whether it is open, and how the
 * third party knows it. Asked again for every authorisation and every read (ADR-0026); never stored.
 */
public record OwnedAccount(AccountId id, CustomerId owner, boolean open, Iban iban, Currency currency) {

    public OwnedAccount {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(iban, "iban");
        Objects.requireNonNull(currency, "currency");
    }

    public boolean isOpenAccountOf(CustomerId customer) {
        return open && owner.equals(customer);
    }
}
