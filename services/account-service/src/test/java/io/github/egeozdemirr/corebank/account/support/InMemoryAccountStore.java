package io.github.egeozdemirr.corebank.account.support;

import io.github.egeozdemirr.corebank.account.application.AccountBalance;
import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.application.port.AccountListing;
import io.github.egeozdemirr.corebank.account.application.port.AccountLocker;
import io.github.egeozdemirr.corebank.account.application.port.AccountReader;
import io.github.egeozdemirr.corebank.account.application.port.AccountWriter;
import io.github.egeozdemirr.corebank.account.application.port.BalanceReader;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.account.AccountType;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerOwner;
import io.github.egeozdemirr.corebank.account.domain.identity.Iban;
import io.github.egeozdemirr.corebank.account.domain.money.Money;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Fake of the account ports. Like the real store it hands out copies, so a test only sees changes that were
 * explicitly written back with {@link #update}. Derived balances are summed from the given ledger, as in the real
 * {@link BalanceReader}.
 */
public final class InMemoryAccountStore implements AccountReader, AccountWriter, AccountLocker, BalanceReader,
        AccountListing {

    private static final Comparator<Account> NEWEST_FIRST = Comparator.comparing(Account::openedAt)
            .thenComparing(account -> account.id().value()).reversed();

    private final InMemoryLedger ledger;
    private final Map<AccountId, Account> accounts = new LinkedHashMap<>();
    private final List<AccountId> lockOrder = new ArrayList<>();
    private final List<AccountId> updateOrder = new ArrayList<>();

    public InMemoryAccountStore(InMemoryLedger ledger) {
        this.ledger = ledger;
    }

    @Override
    public Optional<Account> findById(AccountId accountId) {
        return Optional.ofNullable(accounts.get(accountId)).map(InMemoryAccountStore::copy);
    }

    @Override
    public Optional<Account> findByIban(Iban iban) {
        return accounts.values().stream()
                .filter(account -> account.iban().equals(iban))
                .findFirst()
                .map(InMemoryAccountStore::copy);
    }

    @Override
    public Optional<Account> findFundingAccount(Currency currency) {
        return accounts.values().stream()
                .filter(account -> account.type() == AccountType.FUNDING && account.currency().equals(currency))
                .findFirst()
                .map(InMemoryAccountStore::copy);
    }

    @Override
    public Optional<Account> lockForPosting(AccountId accountId) {
        Optional<Account> account = findById(accountId);
        account.filter(candidate -> candidate.type().materialisesBalance())
                .ifPresent(locked -> lockOrder.add(locked.id()));
        return account;
    }

    @Override
    public void add(Account account) {
        accounts.put(account.id(), copy(account));
    }

    @Override
    public void update(Account account) {
        accounts.put(account.id(), copy(account));
        updateOrder.add(account.id());
    }

    @Override
    public Optional<AccountBalance> findBalance(AccountId accountId) {
        return Optional.ofNullable(accounts.get(accountId))
                .map(account -> new AccountBalance(account.id(), account.iban(), balanceOf(account)));
    }

    @Override
    public PageResult<Account> listAll(PageQuery pageQuery) {
        return page(account -> true, pageQuery);
    }

    @Override
    public PageResult<Account> listOwnedBy(CustomerId customerId, PageQuery pageQuery) {
        return page(account -> account.owner() instanceof CustomerOwner owner
                && owner.customerId().equals(customerId), pageQuery);
    }

    public Account stored(AccountId accountId) {
        return copy(accounts.get(accountId));
    }

    /** Accounts locked by {@link #lockForPosting}, in call order; unlocked (derived) accounts are not listed. */
    public List<AccountId> lockOrder() {
        return List.copyOf(lockOrder);
    }

    public List<AccountId> updateOrder() {
        return List.copyOf(updateOrder);
    }

    private PageResult<Account> page(Predicate<Account> included, PageQuery pageQuery) {
        List<Account> matching = accounts.values().stream().filter(included).sorted(NEWEST_FIRST).toList();
        List<Account> onPage = matching.stream().skip((long) pageQuery.page() * pageQuery.size())
                .limit(pageQuery.size()).map(InMemoryAccountStore::copy).toList();
        return new PageResult<>(onPage, pageQuery.page(), pageQuery.size(), matching.size());
    }

    private Money balanceOf(Account account) {
        return account.materialisedBalance()
                .orElseGet(() -> ledger.balanceOf(account.id(), account.currency()));
    }

    private static Account copy(Account account) {
        if (!account.type().materialisesBalance()) {
            return Account.restoreWithLedgerBalance(account.id(), account.iban(), account.owner(),
                    account.currency(), account.openedAt(), account.status());
        }
        return Account.restore(account.id(), account.iban(), account.owner(), account.openedAt(), account.status(),
                account.balance());
    }
}
