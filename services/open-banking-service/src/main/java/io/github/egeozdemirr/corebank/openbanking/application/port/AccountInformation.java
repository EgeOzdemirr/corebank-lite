package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.application.AccountBalance;
import io.github.egeozdemirr.corebank.openbanking.application.EntryPage;
import io.github.egeozdemirr.corebank.openbanking.application.PageRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import java.util.Optional;

/**
 * account-service's balances and ledger lines of customer accounts (ADR-0026). Empty when account-service knows no
 * such customer account; {@code AccountDirectoryUnavailableException} when it cannot be asked. Whose account it is,
 * the caller checks with {@link AccountDirectory} first.
 */
public interface AccountInformation {

    Optional<AccountBalance> balanceOf(AccountId account);

    Optional<EntryPage> entriesOf(AccountId account, PageRequest page);
}
