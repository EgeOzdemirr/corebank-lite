package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidConsentException;
import java.util.HashSet;
import java.util.List;

/**
 * The accounts a consent covers: at least one, none twice, in the order the third party asked for them.
 *
 * @param ids the accounts' ids
 */
public record ConsentedAccounts(List<AccountId> ids) {

    public ConsentedAccounts {
        if (ids == null || ids.isEmpty()) {
            throw new InvalidConsentException("A consent covers at least one account");
        }
        if (new HashSet<>(ids).size() != ids.size()) {
            throw new InvalidConsentException("A consent lists each account once");
        }
        ids = List.copyOf(ids);
    }
}
