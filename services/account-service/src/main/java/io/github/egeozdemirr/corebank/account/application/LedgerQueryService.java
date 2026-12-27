package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.application.port.AccountReader;
import io.github.egeozdemirr.corebank.account.application.port.LedgerReader;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.account.AccountType;
import io.github.egeozdemirr.corebank.account.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.ledger.LedgerEntry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ledger entries as other services read them; people look through {@link ViewAccountsService} (ADR-0037). */
@Service
@Transactional(readOnly = true)
public class LedgerQueryService {

    private final AccountReader accountReader;
    private final LedgerReader ledgerReader;

    public LedgerQueryService(AccountReader accountReader, LedgerReader ledgerReader) {
        this.accountReader = accountReader;
        this.ledgerReader = ledgerReader;
    }

    /**
     * For another service, not a person: only customer accounts, like {@link AccountQueryService#getCustomerAccount};
     * whose account it is, the caller checks itself (open-banking-service, ADR-0026).
     */
    public PageResult<LedgerEntry> getCustomerAccountEntries(AccountId accountId, PageQuery pageQuery) {
        if (accountReader.findById(accountId).filter(account -> account.type() == AccountType.CUSTOMER).isEmpty()) {
            throw new AccountNotFoundException(accountId);
        }
        return ledgerReader.findEntries(accountId, pageQuery);
    }
}
