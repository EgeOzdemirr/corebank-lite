package io.github.egeozdemirr.corebank.account.domain.ledger;

import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.exception.InvalidPostingException;
import io.github.egeozdemirr.corebank.account.domain.exception.PostingNotReversibleException;
import io.github.egeozdemirr.corebank.account.domain.exception.UnbalancedPostingException;
import io.github.egeozdemirr.corebank.account.domain.money.Money;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * A balanced set of ledger entries recorded together. Invariant: at least two lines, one currency, one posting type,
 * every line belongs to this posting, and the signed amounts sum to zero (double-entry bookkeeping). A REVERSAL, and
 * only a REVERSAL, names the posting it reverses.
 */
public final class Posting {

    private static final int MINIMUM_ENTRIES = 2;
    private static final String MESSAGE_PREFIX = "Posting ";

    private final PostingId id;
    private final List<LedgerEntry> entries;
    private final PostingId reverses;

    private Posting(PostingId id, List<LedgerEntry> entries, PostingId reverses) {
        this.id = Objects.requireNonNull(id, "id");
        this.entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        this.reverses = reverses;
        requireEnoughEntries();
        requireEntriesOfThisPosting();
        requireSingleType();
        requireBalanced();
        requireReversalNamesOriginal();
    }

    /** Validates and wraps entries that were built elsewhere, for example a multi-leg posting. */
    public static Posting of(PostingId id, List<LedgerEntry> entries) {
        return new Posting(id, entries, null);
    }

    /** Like {@link #of(PostingId, List)}, for a posting read back together with the posting it reverses, if any. */
    public static Posting of(PostingId id, List<LedgerEntry> entries, Optional<PostingId> reverses) {
        return new Posting(id, entries, reverses.orElse(null));
    }

    /** Moves {@code amount} from the debited account to the credited account. */
    public static Posting between(PostingId id, PostingType type, AccountId debitedAccount, AccountId creditedAccount,
                                  Money amount, Instant postedAt) {
        if (debitedAccount.equals(creditedAccount)) {
            throw new InvalidPostingException("A posting cannot debit and credit the same account " + debitedAccount);
        }
        return new Posting(id, List.of(
                new LedgerEntry(LedgerEntryId.newId(), id, debitedAccount, EntryDirection.DEBIT, amount, type,
                        postedAt),
                new LedgerEntry(LedgerEntryId.newId(), id, creditedAccount, EntryDirection.CREDIT, amount, type,
                        postedAt)),
                null);
    }

    /**
     * The posting that moves this one's money back: the same accounts and amounts in the opposite directions. The
     * original stays as it is; ledger rows are never changed (ADR-0002, ADR-0009).
     */
    public Posting reversedAs(PostingId reversalId, Instant postedAt) {
        if (!type().reversible()) {
            throw new PostingNotReversibleException(id, type());
        }
        List<LedgerEntry> opposite = entries.stream()
                .map(entry -> new LedgerEntry(LedgerEntryId.newId(), reversalId, entry.accountId(),
                        entry.direction().opposite(), entry.amount(), PostingType.REVERSAL, postedAt))
                .toList();
        return new Posting(reversalId, opposite, id);
    }

    public PostingId id() {
        return id;
    }

    public List<LedgerEntry> entries() {
        return entries;
    }

    public PostingType type() {
        return entries.getFirst().postingType();
    }

    public Instant postedAt() {
        return entries.getFirst().postedAt();
    }

    /** The posting this one reverses; present for a REVERSAL only. */
    public Optional<PostingId> reverses() {
        return Optional.ofNullable(reverses);
    }

    /**
     * True if the other posting moves the same amounts between the same accounts in the same directions for the same
     * reason. Ids and timestamps are ignored: this is how a retried request is told apart from a conflicting one.
     */
    public boolean describesSameMovementAs(Posting other) {
        return type() == other.type() && reverses().equals(other.reverses()) && movements().equals(other.movements());
    }

    /** Distinct accounts of this posting in lock order (see {@link AccountId#compareTo}). */
    public List<AccountId> accountIdsInLockOrder() {
        return entries.stream().map(LedgerEntry::accountId).distinct().sorted().toList();
    }

    private Map<AccountId, Money> movements() {
        return entries.stream().collect(Collectors.toMap(LedgerEntry::accountId, LedgerEntry::signedAmount,
                Money::plus));
    }

    private void requireEnoughEntries() {
        if (entries.size() < MINIMUM_ENTRIES) {
            throw new InvalidPostingException(MESSAGE_PREFIX + id + " needs at least " + MINIMUM_ENTRIES + " entries");
        }
    }

    private void requireEntriesOfThisPosting() {
        boolean foreignEntry = entries.stream().anyMatch(entry -> !entry.postingId().equals(id));
        if (foreignEntry) {
            throw new InvalidPostingException(MESSAGE_PREFIX + id + " contains entries of another posting");
        }
    }

    private void requireSingleType() {
        boolean mixedTypes = entries.stream().map(LedgerEntry::postingType).distinct().count() > 1;
        if (mixedTypes) {
            throw new InvalidPostingException(MESSAGE_PREFIX + id + " mixes posting types");
        }
    }

    private void requireReversalNamesOriginal() {
        if ((type() == PostingType.REVERSAL) != (reverses != null)) {
            throw new InvalidPostingException(MESSAGE_PREFIX + id + " of type " + type()
                    + (reverses == null ? " must name the posting it reverses" : " cannot reverse a posting"));
        }
        if (id.equals(reverses)) {
            throw new InvalidPostingException(MESSAGE_PREFIX + id + " cannot reverse itself");
        }
    }

    private void requireBalanced() {
        Money first = entries.getFirst().amount();
        Money sum = entries.stream()
                .map(LedgerEntry::signedAmount)
                .reduce(Money.zero(first.currency()), Money::plus);
        if (!sum.isZero()) {
            throw new UnbalancedPostingException(id, sum);
        }
    }
}
