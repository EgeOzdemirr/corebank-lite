package io.github.egeozdemirr.corebank.account.application;

import static io.github.egeozdemirr.corebank.account.support.TestAccounts.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.exception.InsufficientFundsException;
import io.github.egeozdemirr.corebank.account.domain.exception.PostingAlreadyReversedException;
import io.github.egeozdemirr.corebank.account.domain.exception.PostingConflictException;
import io.github.egeozdemirr.corebank.account.domain.exception.PostingNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.exception.PostingNotReversibleException;
import io.github.egeozdemirr.corebank.account.domain.ledger.Posting;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingType;
import io.github.egeozdemirr.corebank.account.domain.money.Money;
import io.github.egeozdemirr.corebank.account.support.InMemoryAccountStore;
import io.github.egeozdemirr.corebank.account.support.InMemoryLedger;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Compensating reversal of a transfer posting (ADR-0009). */
class ReverseTransferServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-07T09:30:00Z");

    private final InMemoryLedger ledger = new InMemoryLedger();
    private final InMemoryAccountStore accounts = new InMemoryAccountStore(ledger);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final LedgerPostingService ledgerPostingService = new LedgerPostingService(accounts, accounts, ledger);
    private final PostTransferService postTransferService = new PostTransferService(ledgerPostingService, ledger,
            clock);
    private final ReverseTransferService service = new ReverseTransferService(ledgerPostingService, ledger, clock);
    private Account payer;
    private Account payee;
    private PostingId transferId;

    @BeforeEach
    void postATransfer() {
        payer = TestAccounts.customerAccount("100.00");
        payee = TestAccounts.customerAccount("0.00");
        accounts.add(payer);
        accounts.add(payee);
        transferId = PostingId.newId();
        postTransferService.post(new PostTransferCommand(transferId, payer.id(), payee.id(), money("40.00")));
    }

    @Test
    void reversal_movesTheMoneyBackAsANewPosting() {
        PostingId reversalId = PostingId.newId();

        ReverseTransferResult result = service.reverse(new ReverseTransferCommand(reversalId, transferId));

        assertThat(result).isEqualTo(new ReverseTransferResult(reversalId, transferId, NOW, false));
        assertThat(balanceOf(payer.id())).isEqualTo(money("100.00"));
        assertThat(balanceOf(payee.id())).isEqualTo(money("0.00"));
        assertThat(ledger.postings()).extracting(Posting::type)
                .containsExactly(PostingType.TRANSFER, PostingType.REVERSAL);
    }

    @Test
    void retriedReversal_returnsTheOriginalResult() {
        PostingId reversalId = PostingId.newId();
        service.reverse(new ReverseTransferCommand(reversalId, transferId));

        ReverseTransferResult retry = service.reverse(new ReverseTransferCommand(reversalId, transferId));

        assertThat(retry.alreadyPosted()).isTrue();
        assertThat(ledger.postings()).hasSize(2);
        assertThat(balanceOf(payer.id())).isEqualTo(money("100.00"));
    }

    @Test
    void secondReversalUnderAnotherId_isRefused() {
        service.reverse(new ReverseTransferCommand(PostingId.newId(), transferId));

        assertThatThrownBy(() -> service.reverse(new ReverseTransferCommand(PostingId.newId(), transferId)))
                .isInstanceOf(PostingAlreadyReversedException.class);
        assertThat(ledger.postings()).hasSize(2);
    }

    @Test
    void reversalIdUsedByAnotherPosting_isAConflict() {
        PostingId otherTransfer = PostingId.newId();
        postTransferService.post(new PostTransferCommand(otherTransfer, payer.id(), payee.id(), money("10.00")));

        assertThatThrownBy(() -> service.reverse(new ReverseTransferCommand(otherTransfer, transferId)))
                .isInstanceOf(PostingConflictException.class);
    }

    @Test
    void unknownPosting_isNotFound() {
        assertThatThrownBy(() -> service.reverse(new ReverseTransferCommand(PostingId.newId(), PostingId.newId())))
                .isInstanceOf(PostingNotFoundException.class);
    }

    @Test
    void reversalOfAReversal_isRefused() {
        PostingId reversalId = PostingId.newId();
        service.reverse(new ReverseTransferCommand(reversalId, transferId));

        assertThatThrownBy(() -> service.reverse(new ReverseTransferCommand(PostingId.newId(), reversalId)))
                .isInstanceOf(PostingNotReversibleException.class);
    }

    /** The money already left the credited account: the reversal is refused rather than overdrawing it. */
    @Test
    void creditedAccountWithoutTheMoney_refusesTheReversal() {
        Account elsewhere = TestAccounts.customerAccount("0.00");
        accounts.add(elsewhere);
        postTransferService.post(new PostTransferCommand(PostingId.newId(), payee.id(), elsewhere.id(),
                money("30.00")));

        assertThatThrownBy(() -> service.reverse(new ReverseTransferCommand(PostingId.newId(), transferId)))
                .isInstanceOf(InsufficientFundsException.class);
        assertThat(balanceOf(payee.id())).isEqualTo(money("10.00"));
    }

    private Money balanceOf(AccountId accountId) {
        return accounts.stored(accountId).balance();
    }
}
