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
import io.github.egeozdemirr.corebank.account.support.InMemoryAccountStore;
import io.github.egeozdemirr.corebank.account.support.InMemoryLedger;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class QueryServicesTest {

    private static final Requester ADMINISTRATOR =
            new Requester("a1000000-0000-4000-8000-000000000006", null, true);
    private static final PageQuery FIRST_PAGE = new PageQuery(0, 10);

    private final InMemoryLedger ledger = new InMemoryLedger();
    private final InMemoryAccountStore accounts = new InMemoryAccountStore(ledger);
    private final AccountQueryService accountQueries = new AccountQueryService(accounts, accounts, accounts);
    private final LedgerQueryService ledgerQueries = new LedgerQueryService(accounts, ledger);

    @Test
    void getAccount_andBalance_returnStoredState() {
        Account account = TestAccounts.customerAccount("42.50");
        accounts.add(account);

        AccountDetails details = accountQueries.getAccount(account.id(), ADMINISTRATOR);
        assertThat(details.account()).isEqualTo(account);
        assertThat(details.balance()).isEqualTo(money("42.50"));
        AccountBalance balance = accountQueries.getBalance(account.id(), ADMINISTRATOR);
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

        assertThat(accountQueries.getAccount(funding.id(), ADMINISTRATOR).balance()).isEqualTo(money("-75.00"));
        assertThat(accountQueries.getBalance(funding.id(), ADMINISTRATOR).balance()).isEqualTo(money("-75.00"));
    }

    @Test
    void customerAccount_isFoundByIdAndIbanButFundingAccountIsNot() {
        Account customer = TestAccounts.customerAccount("5.00");
        Account funding = TestAccounts.fundingAccount(TRY);
        accounts.add(customer);
        accounts.add(funding);

        assertThat(accountQueries.getCustomerAccount(customer.id())).isEqualTo(customer);
        assertThat(accountQueries.getCustomerAccount(customer.iban())).isEqualTo(customer);
        assertThatThrownBy(() -> accountQueries.getCustomerAccount(funding.id()))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> accountQueries.getCustomerAccount(funding.iban()))
                .isInstanceOf(AccountNotFoundException.class)
                .message().doesNotContain(funding.iban().value());
    }

    @Test
    void unknownAccount_isNotFoundForEveryQuery() {
        AccountId unknown = AccountId.newId();

        assertThatThrownBy(() -> accountQueries.getAccount(unknown, ADMINISTRATOR))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> accountQueries.getBalance(unknown, ADMINISTRATOR))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> ledgerQueries.getEntries(unknown, ADMINISTRATOR, FIRST_PAGE))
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

        PageResult<LedgerEntry> page = ledgerQueries.getEntries(customer.id(), ADMINISTRATOR, new PageQuery(0, 2));

        assertThat(page.items()).hasSize(2).allSatisfy(entry -> assertThat(entry.accountId()).isEqualTo(customer.id()));
        assertThat(page.totalItems()).isEqualTo(3);
        assertThat(page.items().getFirst().postedAt()).isEqualTo(OPENED_AT.plusSeconds(2));
    }

    /** For open-banking-service (ADR-0026): any customer account, whoever owns it; the caller checks the owner. */
    @Test
    void customerAccountBalanceAndEntries_areReadForAServiceWithoutARequester() {
        Account funding = TestAccounts.fundingAccount(TRY);
        Account customer = TestAccounts.customerAccount("30.00");
        accounts.add(funding);
        accounts.add(customer);
        ledger.append(Posting.between(PostingId.newId(), PostingType.OPENING_DEPOSIT, funding.id(), customer.id(),
                money("30.00"), OPENED_AT));

        assertThat(accountQueries.getCustomerAccountBalance(customer.id()).balance()).isEqualTo(money("30.00"));
        PageResult<LedgerEntry> entries = ledgerQueries.getCustomerAccountEntries(customer.id(), FIRST_PAGE);
        assertThat(entries.totalItems()).isOne();
        assertThat(entries.items().getFirst().accountId()).isEqualTo(customer.id());
    }

    /** The bank's own accounts are no customer's, so a service never reads them, like an unknown account. */
    @Test
    void fundingOrUnknownAccount_isNotFoundForTheServiceReads() {
        Account funding = TestAccounts.fundingAccount(TRY);
        accounts.add(funding);
        AccountId unknown = AccountId.newId();

        assertThatThrownBy(() -> accountQueries.getCustomerAccountBalance(funding.id()))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> ledgerQueries.getCustomerAccountEntries(funding.id(), FIRST_PAGE))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> accountQueries.getCustomerAccountBalance(unknown))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> ledgerQueries.getCustomerAccountEntries(unknown, FIRST_PAGE))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void customer_seesOwnAccountBalanceAndEntries() {
        Account own = TestAccounts.customerAccount("12.00");
        accounts.add(own);
        Requester holder = customerRequester(own);

        assertThat(accountQueries.getAccount(own.id(), holder).account()).isEqualTo(own);
        assertThat(accountQueries.getBalance(own.id(), holder).balance()).isEqualTo(money("12.00"));
        assertThat(ledgerQueries.getEntries(own.id(), holder, FIRST_PAGE).totalItems()).isZero();
    }

    @Test
    void someoneElsesAccount_looksExactlyLikeAnUnknownOne() {
        Account foreign = TestAccounts.customerAccount("12.00");
        Account own = TestAccounts.customerAccount("1.00");
        accounts.add(foreign);
        accounts.add(own);
        Requester holder = customerRequester(own);

        assertThatThrownBy(() -> accountQueries.getAccount(foreign.id(), holder))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> accountQueries.getBalance(foreign.id(), holder))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> ledgerQueries.getEntries(foreign.id(), holder, FIRST_PAGE))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void fundingAccount_isHiddenFromCustomersAndUsersWithoutCustomerId() {
        Account funding = TestAccounts.fundingAccount(TRY);
        accounts.add(funding);
        Requester customer = new Requester("a1000000-0000-4000-8000-000000000001", CustomerId.newId(), false);
        Requester staffWithoutRole = new Requester("a1000000-0000-4000-8000-000000000008", null, false);

        assertThatThrownBy(() -> accountQueries.getAccount(funding.id(), customer))
                .isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> accountQueries.getBalance(funding.id(), staffWithoutRole))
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

        PageResult<AccountDetails> page = accountQueries.listAccounts(FIRST_PAGE, ADMINISTRATOR);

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

        PageResult<AccountDetails> page = accountQueries.listAccounts(FIRST_PAGE, customerRequester(own));

        assertThat(page.items()).extracting(AccountDetails::account).containsExactly(own);
        assertThat(page.totalItems()).isEqualTo(1);
    }

    @Test
    void userWithoutAccountAdminOrCustomer_listsNothingAndLearnsNoTotal() {
        accounts.add(TestAccounts.customerAccount("12.00"));
        Requester staffWithoutRole = new Requester("a1000000-0000-4000-8000-000000000008", null, false);

        PageResult<AccountDetails> page = accountQueries.listAccounts(new PageQuery(1, 5), staffWithoutRole);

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

        PageResult<AccountDetails> second = accountQueries.listAccounts(new PageQuery(1, 2), ADMINISTRATOR);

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

    private static Account openedAt(Instant openedAt, String balance) {
        return Account.restore(AccountId.newId(), TestAccounts.nextIban(), TestAccounts.customerOwner(), openedAt,
                AccountStatus.ACTIVE, money(balance));
    }

    private static Requester customerRequester(Account account) {
        CustomerOwner owner = (CustomerOwner) account.owner();
        return new Requester("a1000000-0000-4000-8000-000000000001", owner.customerId(), false);
    }
}
