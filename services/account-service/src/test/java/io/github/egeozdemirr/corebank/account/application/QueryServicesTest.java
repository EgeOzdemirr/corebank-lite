package io.github.egeozdemirr.corebank.account.application;

import static io.github.egeozdemirr.corebank.account.support.TestAccounts.OPENED_AT;
import static io.github.egeozdemirr.corebank.account.support.TestAccounts.TRY;
import static io.github.egeozdemirr.corebank.account.support.TestAccounts.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.ledger.LedgerEntry;
import io.github.egeozdemirr.corebank.account.domain.ledger.Posting;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingType;
import io.github.egeozdemirr.corebank.account.support.InMemoryAccountStore;
import io.github.egeozdemirr.corebank.account.support.InMemoryLedger;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import org.junit.jupiter.api.Test;

class QueryServicesTest {

    private static final PageQuery FIRST_PAGE = new PageQuery(0, 10);

    private final InMemoryLedger ledger = new InMemoryLedger();
    private final InMemoryAccountStore accounts = new InMemoryAccountStore(ledger);
    private final AccountQueryService accountQueries = new AccountQueryService(accounts, accounts);
    private final LedgerQueryService ledgerQueries = new LedgerQueryService(accounts, ledger);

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
}
