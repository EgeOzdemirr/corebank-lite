package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.AccountDirectoryUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.OwnedAccount;
import io.github.egeozdemirr.corebank.openbanking.application.port.AccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** account-service's accounts as the test sets them up; unknown accounts do not exist. */
public final class FakeAccountDirectory implements AccountDirectory {

    private final Map<AccountId, OwnedAccount> accounts = new HashMap<>();
    private boolean unavailable;

    public void open(AccountId account, CustomerId owner) {
        accounts.put(account, new OwnedAccount(account, owner, true));
    }

    public void closed(AccountId account, CustomerId owner) {
        accounts.put(account, new OwnedAccount(account, owner, false));
    }

    /** Back to no accounts, and up; the Spring test context keeps this fake between tests. */
    public void reset() {
        accounts.clear();
        unavailable = false;
    }

    public void goDown() {
        unavailable = true;
    }

    @Override
    public Optional<OwnedAccount> find(AccountId id) {
        if (unavailable) {
            throw new AccountDirectoryUnavailableException(new IllegalStateException("account-service is down"));
        }
        return Optional.ofNullable(accounts.get(id));
    }
}
