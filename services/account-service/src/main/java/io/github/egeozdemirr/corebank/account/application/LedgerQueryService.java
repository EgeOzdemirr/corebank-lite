package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.application.port.AccountReader;
import io.github.egeozdemirr.corebank.account.application.port.LedgerReader;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.account.AccountType;
import io.github.egeozdemirr.corebank.account.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.ledger.LedgerEntry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
     * An unknown account is reported as not found rather than as an empty page, and so is one the requester may not
     * see (ADR-0012).
     */
    public PageResult<LedgerEntry> getEntries(AccountId accountId, Requester requester, PageQuery pageQuery) {
        if (accountReader.findById(accountId).filter(requester::maySee).isEmpty()) {
            throw new AccountNotFoundException(accountId);
        }
        return ledgerReader.findEntries(accountId, pageQuery);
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
