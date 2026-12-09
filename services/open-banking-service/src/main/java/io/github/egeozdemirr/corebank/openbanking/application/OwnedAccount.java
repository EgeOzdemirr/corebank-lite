package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import java.util.Objects;

/** What open banking needs to know of an account: whose it is and whether it is open. No IBAN, name or balance. */
public record OwnedAccount(AccountId id, CustomerId owner, boolean open) {

    public OwnedAccount {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
    }

    public boolean isOpenAccountOf(CustomerId customer) {
        return open && owner.equals(customer);
    }
}
