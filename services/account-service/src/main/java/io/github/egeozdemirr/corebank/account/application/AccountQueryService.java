package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.application.port.AccountListing;
import io.github.egeozdemirr.corebank.account.application.port.AccountReader;
import io.github.egeozdemirr.corebank.account.application.port.BalanceReader;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.account.AccountType;
import io.github.egeozdemirr.corebank.account.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.identity.Iban;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AccountQueryService {

    private final AccountReader accountReader;
    private final BalanceReader balanceReader;
    private final AccountListing accountListing;

    public AccountQueryService(AccountReader accountReader, BalanceReader balanceReader,
                               AccountListing accountListing) {
        this.accountReader = accountReader;
        this.balanceReader = balanceReader;
        this.accountListing = accountListing;
    }

    /**
     * The balance comes from {@link BalanceReader}, so funding accounts show their ledger-derived balance too. An
     * account the requester may not see is reported as not found, so its existence is not revealed (ADR-0012).
     */
    public AccountDetails getAccount(AccountId accountId, Requester requester) {
        Account account = visibleAccount(accountId, requester);
        return new AccountDetails(account, balanceOf(accountId).balance());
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

    /** Same visibility rule as {@link #getAccount(AccountId, Requester)}. */
    public AccountBalance getBalance(AccountId accountId, Requester requester) {
        visibleAccount(accountId, requester);
        return balanceOf(accountId);
    }

    /**
     * The accounts the requester may see, newest first, by the rule of {@link Requester#maySee}: an account
     * administrator every account, a customer their own, anyone else none (an empty page, not a refusal, so that the
     * answer is the same as for a customer without accounts).
     */
    public PageResult<AccountDetails> listAccounts(PageQuery pageQuery, Requester requester) {
        return accountsVisibleTo(requester, pageQuery).map(this::withBalance);
    }

    private PageResult<Account> accountsVisibleTo(Requester requester, PageQuery pageQuery) {
        if (requester.accountAdministrator()) {
            return accountListing.listAll(pageQuery);
        }
        if (requester.customerId() == null) {
            return PageResult.empty(pageQuery);
        }
        return accountListing.listOwnedBy(requester.customerId(), pageQuery);
    }

    /** Only the few funding accounts derive their balance, so a page costs one extra query per funding account. */
    private AccountDetails withBalance(Account account) {
        return new AccountDetails(account,
                account.materialisedBalance().orElseGet(() -> balanceOf(account.id()).balance()));
    }

    private Account visibleAccount(AccountId accountId, Requester requester) {
        return accountReader.findById(accountId)
                .filter(requester::maySee)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    private AccountBalance balanceOf(AccountId accountId) {
        return balanceReader.findBalance(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    private static boolean isCustomerAccount(Account account) {
        return account.type() == AccountType.CUSTOMER;
    }
}
