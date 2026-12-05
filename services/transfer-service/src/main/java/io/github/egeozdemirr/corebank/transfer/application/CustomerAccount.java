package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.account.AccountReference;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import java.util.Objects;

/**
 * A customer account as account-service reports it: enough to reference it in a transfer, its owner, and whether it
 * is open.
 *
 * @param owner the customer who owns the account; {@code null} if account-service did not say (an older version),
 *              in which case nobody counts as its owner
 */
public record CustomerAccount(AccountReference reference, CustomerId owner, boolean active) {

    public CustomerAccount {
        Objects.requireNonNull(reference, "reference");
    }

    public boolean isOwnedBy(CustomerId customer) {
        return owner != null && owner.equals(customer);
    }
}
