package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.application.OwnedAccount;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import java.util.Optional;

/**
 * account-service's answer about an account, read at the moment it is needed: ownership and status can change after a
 * consent was granted (ADR-0026). Fails with {@code AccountDirectoryUnavailableException} if account-service does not
 * answer.
 */
public interface AccountDirectory {

    /** Empty if there is no such customer account. */
    Optional<OwnedAccount> find(AccountId id);
}
