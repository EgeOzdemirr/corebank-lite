package io.github.egeozdemirr.corebank.account.domain.ledger;

import static io.github.egeozdemirr.corebank.account.support.TestAccounts.OPENED_AT;
import static io.github.egeozdemirr.corebank.account.support.TestAccounts.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.exception.InvalidPostingException;
import io.github.egeozdemirr.corebank.account.domain.exception.PostingNotReversibleException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A reversal is a new posting with the opposite lines of a transfer (ADR-0009). */
class PostingReversalTest {

    private static final Instant REVERSED_AT = OPENED_AT.plusSeconds(3600);

    private final AccountId payer = new AccountId(UUID.fromString("00000000-0000-0000-0000-000000000001"));
    private final AccountId payee = new AccountId(UUID.fromString("00000000-0000-0000-0000-000000000002"));
    private final Posting transfer = Posting.between(PostingId.newId(), PostingType.TRANSFER, payer, payee,
            money("40.00"), OPENED_AT);

    @Test
    void reversal_movesTheSameAmountBackAndNamesTheOriginal() {
        PostingId reversalId = PostingId.newId();

        Posting reversal = transfer.reversedAs(reversalId, REVERSED_AT);

        assertThat(reversal.id()).isEqualTo(reversalId);
        assertThat(reversal.type()).isEqualTo(PostingType.REVERSAL);
        assertThat(reversal.reverses()).contains(transfer.id());
        assertThat(reversal.postedAt()).isEqualTo(REVERSED_AT);
        assertThat(reversal.entries()).extracting(LedgerEntry::accountId, LedgerEntry::direction, LedgerEntry::amount)
                .containsExactly(
                        tuple(payer, EntryDirection.CREDIT, money("40.00")),
                        tuple(payee, EntryDirection.DEBIT, money("40.00")));
        assertThat(transfer.reverses()).isEmpty();
    }

    @Test
    void onlyTransfers_canBeReversed() {
        Posting deposit = Posting.between(PostingId.newId(), PostingType.OPENING_DEPOSIT, payer, payee,
                money("1.00"), OPENED_AT);
        Posting reversal = transfer.reversedAs(PostingId.newId(), REVERSED_AT);

        assertThatThrownBy(() -> deposit.reversedAs(PostingId.newId(), REVERSED_AT))
                .isInstanceOf(PostingNotReversibleException.class);
        assertThatThrownBy(() -> reversal.reversedAs(PostingId.newId(), REVERSED_AT))
                .isInstanceOf(PostingNotReversibleException.class);
    }

    @Test
    void postingCannotReverseItself() {
        assertThatThrownBy(() -> transfer.reversedAs(transfer.id(), REVERSED_AT))
                .isInstanceOf(InvalidPostingException.class);
    }

    @Test
    void reversalAndOriginalName_belongTogether() {
        Posting reversal = transfer.reversedAs(PostingId.newId(), REVERSED_AT);

        assertThatThrownBy(() -> Posting.of(reversal.id(), reversal.entries()))
                .isInstanceOf(InvalidPostingException.class);
        assertThatThrownBy(() -> Posting.of(transfer.id(), transfer.entries(), Optional.of(PostingId.newId())))
                .isInstanceOf(InvalidPostingException.class);
        assertThat(Posting.of(reversal.id(), reversal.entries(), reversal.reverses()).reverses())
                .isEqualTo(reversal.reverses());
    }

    /** A retried reversal is told apart from one that reuses the id for another posting's reversal. */
    @Test
    void sameMovement_includesThePostingThatIsReversed() {
        PostingId reversalId = PostingId.newId();
        Posting reversal = transfer.reversedAs(reversalId, REVERSED_AT);
        Posting otherTransfer = Posting.between(PostingId.newId(), PostingType.TRANSFER, payer, payee,
                money("40.00"), OPENED_AT);

        assertThat(reversal.describesSameMovementAs(transfer.reversedAs(reversalId, REVERSED_AT.plusSeconds(1))))
                .isTrue();
        assertThat(reversal.describesSameMovementAs(otherTransfer.reversedAs(reversalId, REVERSED_AT))).isFalse();
        assertThat(List.of(PostingType.values())).filteredOn(PostingType::reversible)
                .containsExactly(PostingType.TRANSFER);
    }
}
