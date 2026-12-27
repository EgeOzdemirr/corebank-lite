package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.application.port.AccountListing;
import io.github.egeozdemirr.corebank.account.application.port.AccountReader;
import io.github.egeozdemirr.corebank.account.application.port.AccountViewPublisher;
import io.github.egeozdemirr.corebank.account.application.port.BalanceReader;
import io.github.egeozdemirr.corebank.account.application.port.LedgerReader;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.ledger.LedgerEntry;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Accounts as people see them: by the visibility rule of {@link Requester} (ADR-0012), with a record of what staff look
 * at (ADR-0037). The record is stored in the same transaction, before the answer, so a view that cannot be recorded is
 * not shown. Other services read through {@link AccountQueryService} and {@link LedgerQueryService}.
 *
 * <p>An account somebody may not see is reported as not found, so its existence is not revealed. That exception does
 * not roll back: the refusal is recorded too.
 */
@Service
@Transactional(noRollbackFor = AccountNotFoundException.class)
public class ViewAccountsService {

    private final AccountReader accountReader;
    private final BalanceReader balanceReader;
    private final AccountListing accountListing;
    private final LedgerReader ledgerReader;
    private final AccountViewPublisher views;
    private final Clock clock;

    public ViewAccountsService(AccountReader accountReader, BalanceReader balanceReader, AccountListing accountListing,
                               LedgerReader ledgerReader, AccountViewPublisher views, Clock clock) {
        this.accountReader = accountReader;
        this.balanceReader = balanceReader;
        this.accountListing = accountListing;
        this.ledgerReader = ledgerReader;
        this.views = views;
        this.clock = clock;
    }

    /** The balance comes from {@link BalanceReader}, so funding accounts show their ledger-derived balance too. */
    public AccountDetails getAccount(AccountId accountId, AccountViewer viewer) {
        Account account = visibleAccount(accountId, viewer, ViewedResource.ACCOUNT);
        return new AccountDetails(account, balanceOf(accountId).balance());
    }

    public AccountBalance getBalance(AccountId accountId, AccountViewer viewer) {
        visibleAccount(accountId, viewer, ViewedResource.BALANCE);
        return balanceOf(accountId);
    }

    /** An unknown account is reported as not found rather than as an empty page. */
    public PageResult<LedgerEntry> getEntries(AccountId accountId, AccountViewer viewer, PageQuery pageQuery) {
        visibleAccount(accountId, viewer, ViewedResource.LEDGER_ENTRIES);
        return ledgerReader.findEntries(accountId, pageQuery);
    }

    /**
     * The accounts the viewer may see, newest first, by the rule of {@link Requester#maySee}: an account administrator
     * every account, a customer their own, anyone else none (an empty page, not a refusal, so that the answer is the
     * same as for a customer without accounts).
     */
    public PageResult<AccountDetails> listAccounts(PageQuery pageQuery, AccountViewer viewer) {
        PageResult<AccountDetails> page = accountsVisibleTo(viewer.requester(), pageQuery).map(this::withBalance);
        recordIfShownToStaff(viewer, ViewedResource.ACCOUNT_LIST,
                page.items().stream().map(details -> details.account().id()).toList());
        return page;
    }

    private Account visibleAccount(AccountId accountId, AccountViewer viewer, ViewedResource resource) {
        Account account = accountReader.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
        if (!viewer.requester().maySee(account)) {
            publish(viewer, resource, AccountView.Outcome.REFUSED, List.of(accountId));
            throw new AccountNotFoundException(accountId);
        }
        recordIfShownToStaff(viewer, resource, List.of(accountId));
        return account;
    }

    private void recordIfShownToStaff(AccountViewer viewer, ViewedResource resource, List<AccountId> accounts) {
        if (viewer.isRecorded()) {
            publish(viewer, resource, AccountView.Outcome.SHOWN, accounts);
        }
    }

    private void publish(AccountViewer viewer, ViewedResource resource, AccountView.Outcome outcome,
                         List<AccountId> accounts) {
        views.publish(new AccountView(viewer, resource, outcome, accounts, clock.instant()));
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

    private AccountBalance balanceOf(AccountId accountId) {
        return balanceReader.findBalance(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));
    }
}
