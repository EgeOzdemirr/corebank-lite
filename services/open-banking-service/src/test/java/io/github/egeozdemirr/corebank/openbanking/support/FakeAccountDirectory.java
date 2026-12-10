package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.AccountDirectoryUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.Iban;
import io.github.egeozdemirr.corebank.openbanking.application.OwnedAccount;
import io.github.egeozdemirr.corebank.openbanking.application.port.AccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import java.util.Currency;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** account-service's accounts as the test sets them up; unknown accounts do not exist. */
public final class FakeAccountDirectory implements AccountDirectory {

    /** Synthetic IBANs: Turkish format with the synthetic bank code 99999, numbered in the order accounts appear. */
    private static final String IBAN_PREFIX = "TR339999900";
    private static final String IBAN_NUMBER_FORMAT = "%015d";
    private static final Currency TRY = Currency.getInstance("TRY");

    private final Map<AccountId, OwnedAccount> accounts = new HashMap<>();
    private boolean unavailable;

    public void open(AccountId account, CustomerId owner) {
        accounts.put(account, new OwnedAccount(account, owner, true, ibanOf(account), TRY));
    }

    public void closed(AccountId account, CustomerId owner) {
        accounts.put(account, new OwnedAccount(account, owner, false, ibanOf(account), TRY));
    }

    /** The IBAN this fake reports for the account, the same whether it is open or closed. */
    public Iban ibanOf(AccountId account) {
        OwnedAccount known = accounts.get(account);
        if (known != null) {
            return known.iban();
        }
        return new Iban(IBAN_PREFIX + String.format(Locale.ROOT, IBAN_NUMBER_FORMAT, accounts.size() + 1));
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
