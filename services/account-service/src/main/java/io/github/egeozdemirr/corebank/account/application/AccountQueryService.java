package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.application.port.AccountReader;
import io.github.egeozdemirr.corebank.account.application.port.BalanceReader;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.account.AccountType;
import io.github.egeozdemirr.corebank.account.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.identity.Iban;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Customer accounts as other services read them; people look through {@link ViewAccountsService} (ADR-0037). */
@Service
@Transactional(readOnly = true)
public class AccountQueryService {

    private final AccountReader accountReader;
    private final BalanceReader balanceReader;

    public AccountQueryService(AccountReader accountReader, BalanceReader balanceReader) {
        this.accountReader = accountReader;
        this.balanceReader = balanceReader;
    }

    /** The bank's own accounts are not transfer endpoints, so they are reported as not found. */
    public Account getCustomerAccount(AccountId accountId) {
        return accountReader.findById(accountId)
                .filter(AccountQueryService::isCustomerAccount)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    /** Same visibility rule as {@link #getCustomerAccount(AccountId)}. */
    public Account getCustomerAccount(Iban iban) {
        return accountReader.findByIban(iban)
                .filter(AccountQueryService::isCustomerAccount)
                .orElseThrow(() -> new AccountNotFoundException(iban));
    }

    /**
     * For another service, not a person: the visibility rule of {@link #getCustomerAccount(AccountId)}, so the bank's
     * own accounts are not found. Whose account it is, the caller checks itself (open-banking-service, ADR-0026).
     */
    public AccountBalance getCustomerAccountBalance(AccountId accountId) {
        getCustomerAccount(accountId);
        return balanceOf(accountId);
    }

    private AccountBalance balanceOf(AccountId accountId) {
        return balanceReader.findBalance(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    private static boolean isCustomerAccount(Account account) {
        return account.type() == AccountType.CUSTOMER;
    }
}
