package io.github.egeozdemirr.corebank.account.application;

import static io.github.egeozdemirr.corebank.account.support.TestAccounts.OPENED_AT;
import static io.github.egeozdemirr.corebank.account.support.TestAccounts.TRY;
import static io.github.egeozdemirr.corebank.account.support.TestAccounts.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.account.AccountStatus;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerOwner;
import io.github.egeozdemirr.corebank.account.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.ledger.LedgerEntry;
import io.github.egeozdemirr.corebank.account.domain.ledger.Posting;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingType;
import io.github.egeozdemirr.corebank.account.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.account.support.InMemoryAccountStore;
import io.github.egeozdemirr.corebank.account.support.InMemoryLedger;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ViewAccountsServiceTest {

    private static final AccountViewer ADMINISTRATOR = new AccountViewer(
            new Requester("a1000000-0000-4000-8000-000000000006", null, true), ViewReason.CUSTOMER_REQUEST);
    private static final Instant VIEWED_AT = Instant.parse("2026-12-27T15:00:00Z");
    private static final PageQuery FIRST_PAGE = new PageQuery(0, 10);

    private final InMemoryLedger ledger = new InMemoryLedger();
    private final InMemoryAccountStore accounts = new InMemoryAccountStore(ledger);
    private final List<AccountView> recorded = new ArrayList<>();
    private final ViewAccountsService views = new ViewAccountsService(accounts, accounts, accounts, ledger,
            recorded::add, Clock.fixed(VIEWED_AT, ZoneOffset.UTC));

    @Test
    void getAccount_andBalance_returnStoredState() {
        Account account = TestAccounts.customerAccount("42.50");
        accounts.add(account);

        AccountDetails details = views.getAccount(account.id(), ADMINISTRATOR);
        assertThat(details.account()).isEqualTo(account);
        assertThat(details.balance()).isEqualTo(money("42.50"));
        AccountBalance balance = views.getBalance(account.id(), ADMINISTRATOR);
        assertThat(balance.balance()).isEqualTo(money("42.50"));
        assertThat(balance.iban()).isEqualTo(account.iban());
    }

    @Test
    void fundingAccount_showsBalanceDerivedFromTheLedger() {
        Account funding = TestAccounts.fundingAccount(TRY);
        Account customer = TestAccounts.customerAccount("0.00");
        accounts.add(funding);
        accounts.add(customer);
        ledger.append(Posting.between(PostingId.newId(), PostingType.OPENING_DEPOSIT, funding.id(), customer.id(),
                money("75.00"), OPENED_AT));

        assertThat(views.getAccount(funding.id(), ADMINISTRATOR).balance()).isEqualTo(money("-75.00"));
        assertThat(views.getBalance(funding.id(), ADMINISTRATOR).balance()).isEqualTo(money("-75.00"));
    }

    @Test
    void unknownAccount_isNotFoundForEveryQuery() {
        AccountId unknown = AccountId.newId();

        assertThatThrownBy(() -> views.getAccount(unknown, ADMINISTRATOR))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> views.getBalance(unknown, ADMINISTRATOR))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> views.getEntries(unknown, ADMINISTRATOR, FIRST_PAGE))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void getEntries_returnsOnlyTheAccountsLinesPaged() {
        Account funding = TestAccounts.fundingAccount(TRY);
        Account customer = TestAccounts.customerAccount("0.00");
        accounts.add(funding);
        accounts.add(customer);
        for (int i = 0; i < 3; i++) {
            ledger.append(Posting.between(PostingId.newId(), PostingType.OPENING_DEPOSIT, funding.id(),
                    customer.id(), money("10.00"), OPENED_AT.plusSeconds(i)));
        }

        PageResult<LedgerEntry> page = views.getEntries(customer.id(), ADMINISTRATOR, new PageQuery(0, 2));

        assertThat(page.items()).hasSize(2).allSatisfy(entry -> assertThat(entry.accountId()).isEqualTo(customer.id()));
        assertThat(page.totalItems()).isEqualTo(3);
        assertThat(page.items().getFirst().postedAt()).isEqualTo(OPENED_AT.plusSeconds(2));
    }

    @Test
    void customer_seesOwnAccountBalanceAndEntries() {
        Account own = TestAccounts.customerAccount("12.00");
        accounts.add(own);
        AccountViewer holder = holderOf(own);

        assertThat(views.getAccount(own.id(), holder).account()).isEqualTo(own);
        assertThat(views.getBalance(own.id(), holder).balance()).isEqualTo(money("12.00"));
        assertThat(views.getEntries(own.id(), holder, FIRST_PAGE).totalItems()).isZero();
    }

    @Test
    void someoneElsesAccount_looksExactlyLikeAnUnknownOne() {
        Account foreign = TestAccounts.customerAccount("12.00");
        Account own = TestAccounts.customerAccount("1.00");
        accounts.add(foreign);
        accounts.add(own);
        AccountViewer holder = holderOf(own);

        assertThatThrownBy(() -> views.getAccount(foreign.id(), holder))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> views.getBalance(foreign.id(), holder))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> views.getEntries(foreign.id(), holder, FIRST_PAGE))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void fundingAccount_isHiddenFromCustomersAndUsersWithoutCustomerId() {
        Account funding = TestAccounts.fundingAccount(TRY);
        accounts.add(funding);
        AccountViewer customer = withoutReason("a1000000-0000-4000-8000-000000000001", CustomerId.newId());
        AccountViewer staffWithoutRole = withoutReason("a1000000-0000-4000-8000-000000000008", null);

        assertThatThrownBy(() -> views.getAccount(funding.id(), customer))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> views.getBalance(funding.id(), staffWithoutRole))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void administrator_listsEveryAccountNewestFirstWithItsBalance() {
        Account funding = TestAccounts.fundingAccount(TRY);
        Account older = openedAt(OPENED_AT.plusSeconds(1), "3.00");
        Account newer = openedAt(OPENED_AT.plusSeconds(2), "0.00");
        accounts.add(funding);
        accounts.add(older);
        accounts.add(newer);
        ledger.append(Posting.between(PostingId.newId(), PostingType.OPENING_DEPOSIT, funding.id(), older.id(),
                money("3.00"), OPENED_AT));

        PageResult<AccountDetails> page = views.listAccounts(FIRST_PAGE, ADMINISTRATOR);

        assertThat(page.items()).extracting(AccountDetails::account).containsExactly(newer, older, funding);
        assertThat(page.items()).extracting(AccountDetails::balance)
                .containsExactly(money("0.00"), money("3.00"), money("-3.00"));
        assertThat(page.totalItems()).isEqualTo(3);
    }

    @Test
    void customer_listsOnlyTheirOwnAccounts() {
        Account own = TestAccounts.customerAccount("12.00");
        accounts.add(own);
        accounts.add(TestAccounts.customerAccount("40.00"));
        accounts.add(TestAccounts.fundingAccount(TRY));

        PageResult<AccountDetails> page = views.listAccounts(FIRST_PAGE, holderOf(own));

        assertThat(page.items()).extracting(AccountDetails::account).containsExactly(own);
        assertThat(page.totalItems()).isEqualTo(1);
    }

    @Test
    void userWithoutAccountAdminOrCustomer_listsNothingAndLearnsNoTotal() {
        accounts.add(TestAccounts.customerAccount("12.00"));
        AccountViewer staffWithoutRole = withoutReason("a1000000-0000-4000-8000-000000000008", null);

        PageResult<AccountDetails> page = views.listAccounts(new PageQuery(1, 5), staffWithoutRole);

        assertThat(page.items()).isEmpty();
        assertThat(page.totalItems()).isZero();
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(5);
    }

    @Test
    void listing_isPaged() {
        for (int i = 0; i < 3; i++) {
            accounts.add(openedAt(OPENED_AT.plusSeconds(i), "1.00"));
        }

        PageResult<AccountDetails> second = views.listAccounts(new PageQuery(1, 2), ADMINISTRATOR);

        assertThat(second.items()).extracting(details -> details.account().openedAt()).containsExactly(OPENED_AT);
        assertThat(second.totalItems()).isEqualTo(3);
    }

    @Test
    void requesterWithoutActor_isAProgrammingError() {
        assertThatThrownBy(() -> new Requester(null, null, true)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void pageQuery_guardsAgainstProgrammingErrors() {
        assertThatThrownBy(() -> new PageQuery(-1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PageQuery(0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void whatStaffLookAt_isRecordedWithTheReasonAndTheAccount() {
        Account account = TestAccounts.customerAccount("42.50");
        accounts.add(account);

        views.getAccount(account.id(), ADMINISTRATOR);
        views.getBalance(account.id(), ADMINISTRATOR);
        views.getEntries(account.id(), ADMINISTRATOR, FIRST_PAGE);

        assertThat(recorded).extracting(AccountView::resource).containsExactly(ViewedResource.ACCOUNT,
                ViewedResource.BALANCE, ViewedResource.LEDGER_ENTRIES);
        assertThat(recorded).allSatisfy(view -> {
            assertThat(view.viewer()).isEqualTo(ADMINISTRATOR);
            assertThat(view.outcome()).isEqualTo(AccountView.Outcome.SHOWN);
            assertThat(view.accounts()).containsExactly(account.id());
            assertThat(view.viewedAt()).isEqualTo(VIEWED_AT);
        });
    }

    @Test
    void aPageOfTheList_isRecordedWithTheAccountsOnIt_evenIfThereAreNone() {
        Account older = openedAt(OPENED_AT.plusSeconds(1), "3.00");
        Account newer = openedAt(OPENED_AT.plusSeconds(2), "1.00");
        accounts.add(older);
        accounts.add(newer);

        views.listAccounts(new PageQuery(0, 1), ADMINISTRATOR);
        views.listAccounts(new PageQuery(5, 1), ADMINISTRATOR);

        assertThat(recorded).extracting(AccountView::resource).containsOnly(ViewedResource.ACCOUNT_LIST);
        assertThat(recorded).extracting(AccountView::accounts).containsExactly(List.of(newer.id()), List.of());
    }

    @Test
    void whatCustomersSeeOfTheirOwn_isNotRecorded() {
        Account own = TestAccounts.customerAccount("12.00");
        accounts.add(own);

        views.getAccount(own.id(), holderOf(own));
        views.getBalance(own.id(), holderOf(own));
        views.getEntries(own.id(), holderOf(own), FIRST_PAGE);
        views.listAccounts(FIRST_PAGE, holderOf(own));

        assertThat(recorded).isEmpty();
    }

    /** The gateway cannot tell this 404 from a wrong id, so the refusal is recorded here (ADR-0036, ADR-0037). */
    @Test
    void anAccountSomebodyMayNotSee_isRecordedAsRefused_andAnUnknownOneIsNot() {
        Account foreign = TestAccounts.customerAccount("12.00");
        Account own = TestAccounts.customerAccount("1.00");
        accounts.add(foreign);
        accounts.add(own);

        assertThatThrownBy(() -> views.getBalance(foreign.id(), holderOf(own)))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> views.getBalance(AccountId.newId(), holderOf(own)))
                .isInstanceOf(AccountNotFoundException.class);

        assertThat(recorded).singleElement().satisfies(view -> {
            assertThat(view.outcome()).isEqualTo(AccountView.Outcome.REFUSED);
            assertThat(view.accounts()).containsExactly(foreign.id());
            assertThat(view.viewer()).isEqualTo(holderOf(own));
        });
    }

    /** No record, no answer (ADR-0037). */
    @Test
    void aViewThatCannotBeRecorded_isNotShown() {
        Account account = TestAccounts.customerAccount("42.50");
        accounts.add(account);
        ViewAccountsService withoutRecords = new ViewAccountsService(accounts, accounts, accounts, ledger, view -> {
            throw new IllegalStateException("no outbox");
        }, Clock.systemUTC());

        assertThatThrownBy(() -> withoutRecords.getAccount(account.id(), ADMINISTRATOR))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> withoutRecords.listAccounts(FIRST_PAGE, ADMINISTRATOR))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aViewer_givesAReasonExactlyIfTheySeeOtherPeoplesAccounts() {
        Requester administrator = ADMINISTRATOR.requester();
        Requester customer = new Requester("a1000000-0000-4000-8000-000000000001", CustomerId.newId(), false);

        assertThatThrownBy(() -> new AccountViewer(administrator, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AccountViewer(customer, ViewReason.COMPLAINT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Account openedAt(Instant openedAt, String balance) {
        return Account.restore(AccountId.newId(), TestAccounts.nextIban(), TestAccounts.customerOwner(), openedAt,
                AccountStatus.ACTIVE, money(balance));
    }

    private static AccountViewer holderOf(Account account) {
        CustomerOwner owner = (CustomerOwner) account.owner();
        return withoutReason("a1000000-0000-4000-8000-000000000001", owner.customerId());
    }

    private static AccountViewer withoutReason(String userId, CustomerId customerId) {
        return new AccountViewer(new Requester(userId, customerId, false), null);
    }
}
