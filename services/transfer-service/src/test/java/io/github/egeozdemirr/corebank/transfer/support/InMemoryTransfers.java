package io.github.egeozdemirr.corebank.transfer.support;

import io.github.egeozdemirr.corebank.transfer.application.DuplicateIdempotencyKeyException;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.PageQuery;
import io.github.egeozdemirr.corebank.transfer.application.PageResult;
import io.github.egeozdemirr.corebank.transfer.application.ReviewReason;
import io.github.egeozdemirr.corebank.transfer.application.TransferListFilter;
import io.github.egeozdemirr.corebank.transfer.application.port.DailyUsageLedger;
import io.github.egeozdemirr.corebank.transfer.application.port.OverdueApprovalReader;
import io.github.egeozdemirr.corebank.transfer.application.port.RecoveryAttempts;
import io.github.egeozdemirr.corebank.transfer.application.port.RecoveryCandidates;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferEventPublisher;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferListing;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferLocker;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferReader;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferReviewQueue;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferWriter;
import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferEvent;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fake of every persistence port, with the same contracts as the real adapters: stored transfers are copies (changes
 * count only after {@link #update}), the daily total never exceeds its limit and a release goes to the reservation's
 * day. Tests read the recorded state back through the accessors.
 */
public final class InMemoryTransfers implements TransferReader, TransferListing, TransferWriter, TransferLocker,
        DailyUsageLedger,
        TransferEventPublisher, TransferReviewQueue, OverdueApprovalReader, RecoveryCandidates, RecoveryAttempts {

    private final Map<TransferId, Transfer> transfers = new HashMap<>();
    private final Map<TransferId, LocalDate> businessDays = new HashMap<>();
    private final Map<String, TransferId> idempotencyKeys = new HashMap<>();
    private final Map<String, Money> dailyTotals = new HashMap<>();
    private final List<TransferEvent> publishedEvents = new ArrayList<>();
    private final Set<TransferId> flaggedForReview = ConcurrentHashMap.newKeySet();
    private final Map<TransferId, ReviewReason> reviewReasons = new ConcurrentHashMap<>();
    private final Map<TransferId, RecoveryAttempt> recoveryAttempts = new ConcurrentHashMap<>();

    @Override
    public Optional<Transfer> findById(TransferId transferId) {
        return Optional.ofNullable(transfers.get(transferId)).map(InMemoryTransfers::copy);
    }

    @Override
    public PageResult<Transfer> list(TransferListFilter filter, PageQuery page) {
        List<Transfer> matching = transfers.values().stream()
                .filter(transfer -> filter.statusIfRestricted().map(transfer.status()::equals).orElse(true))
                .filter(transfer -> filter.makerIfRestricted().map(transfer.order().maker()::equals).orElse(true))
                .sorted(Comparator.comparing((Transfer transfer) -> transfer.snapshot().timeline().requestedAt())
                        .thenComparing(transfer -> transfer.id().value()).reversed())
                .toList();
        List<Transfer> onPage = matching.stream().skip((long) page.page() * page.size()).limit(page.size())
                .map(InMemoryTransfers::copy).toList();
        return new PageResult<>(onPage, page.page(), page.size(), matching.size());
    }

    @Override
    public Optional<Transfer> findByIdempotencyKey(UserId maker, IdempotencyKey idempotencyKey) {
        return Optional.ofNullable(idempotencyKeys.get(maker + "/" + idempotencyKey)).map(this::stored);
    }

    @Override
    public Optional<Transfer> lockById(TransferId transferId) {
        return findById(transferId);
    }

    /** Like the database's unique index: one transfer per maker and idempotency key. */
    @Override
    public void add(Transfer transfer, LocalDate businessDay, IdempotencyKey idempotencyKey) {
        String makerKey = transfer.order().maker() + "/" + idempotencyKey;
        if (idempotencyKeys.containsKey(makerKey)) {
            throw new DuplicateIdempotencyKeyException(new IllegalStateException("duplicate key in fake"));
        }
        idempotencyKeys.put(makerKey, transfer.id());
        transfers.put(transfer.id(), copy(transfer));
        businessDays.put(transfer.id(), businessDay);
    }

    @Override
    public void update(Transfer transfer) {
        transfers.put(transfer.id(), copy(transfer));
    }

    @Override
    public boolean reserve(AccountId sourceAccount, LocalDate businessDay, Money amount, Money dailyLimit) {
        String key = key(sourceAccount, businessDay);
        Money total = dailyTotals.getOrDefault(key, Money.zero(amount.currency())).plus(amount);
        if (total.isGreaterThan(dailyLimit)) {
            return false;
        }
        dailyTotals.put(key, total);
        return true;
    }

    @Override
    public void release(TransferId transferId) {
        Transfer transfer = transfers.get(transferId);
        String key = key(transfer.order().source().accountId(), businessDays.get(transferId));
        dailyTotals.put(key, Money.of(dailyTotals.get(key).amount().subtract(transfer.order().amount().amount()),
                transfer.order().amount().currency()));
    }

    @Override
    public void publish(TransferEvent event) {
        publishedEvents.add(event);
    }

    @Override
    public void flag(TransferId transferId, ReviewReason reason, Instant detectedAt) {
        flaggedForReview.add(transferId);
        reviewReasons.put(transferId, reason);
    }

    /** Like the real store: APPROVED, approved before the grace ended, due, and not on the review queue. */
    @Override
    public List<RecoveryCandidate> findDue(Instant approvedBefore, Instant now, int limit) {
        return transfers.values().stream()
                .filter(transfer -> transfer.status() == TransferStatus.APPROVED)
                .filter(transfer -> !transfer.snapshot().timeline().approvedAt().orElseThrow().isAfter(approvedBefore))
                .filter(transfer -> !flaggedForReview.contains(transfer.id()))
                .filter(transfer -> isDue(transfer.id(), now))
                .sorted(Comparator.comparing(transfer -> transfer.snapshot().timeline().approvedAt().orElseThrow()))
                .limit(limit)
                .map(transfer -> new RecoveryCandidate(transfer.id(), correlationIdOf(transfer.id()),
                        recoveryAttemptsOf(transfer.id())))
                .toList();
    }

    @Override
    public void recordUnknownOutcome(TransferId transferId, int attempts, Instant attemptedAt, Instant nextAttemptAt) {
        recoveryAttempts.put(transferId, new RecoveryAttempt(attempts, nextAttemptAt));
    }

    public int recoveryAttemptsOf(TransferId transferId) {
        return Optional.ofNullable(recoveryAttempts.get(transferId)).map(RecoveryAttempt::attempts).orElse(0);
    }

    public Optional<Instant> nextRecoveryAttemptOf(TransferId transferId) {
        return Optional.ofNullable(recoveryAttempts.get(transferId)).map(RecoveryAttempt::nextAttemptAt);
    }

    public Optional<ReviewReason> reviewReasonOf(TransferId transferId) {
        return Optional.ofNullable(reviewReasons.get(transferId));
    }

    private boolean isDue(TransferId transferId, Instant now) {
        return nextRecoveryAttemptOf(transferId).map(next -> !next.isAfter(now)).orElse(true);
    }

    /** Like the real reader: by the stored business day of the request; the correlation id is derived from the id. */
    @Override
    public List<OverdueApproval> findRequestedBefore(LocalDate today, int limit) {
        return transfers.values().stream()
                .filter(transfer -> transfer.status() == TransferStatus.PENDING_APPROVAL)
                .filter(transfer -> businessDays.get(transfer.id()).isBefore(today))
                .sorted(Comparator.comparing(transfer -> transfer.snapshot().timeline().requestedAt()))
                .limit(limit)
                .map(transfer -> new OverdueApproval(transfer.id(), correlationIdOf(transfer.id())))
                .toList();
    }

    public static String correlationIdOf(TransferId transferId) {
        return "trace-" + transferId;
    }

    public Transfer stored(TransferId transferId) {
        return copy(transfers.get(transferId));
    }

    public int storedCount() {
        return transfers.size();
    }

    public Money dailyTotal(AccountId sourceAccount, LocalDate businessDay, Money zero) {
        return dailyTotals.getOrDefault(key(sourceAccount, businessDay), zero);
    }

    public List<TransferEvent> publishedEvents() {
        return List.copyOf(publishedEvents);
    }

    public boolean isFlaggedForReview(TransferId transferId) {
        return flaggedForReview.contains(transferId);
    }

    private record RecoveryAttempt(int attempts, Instant nextAttemptAt) {
    }

    private static String key(AccountId account, LocalDate day) {
        return account + "/" + day;
    }

    private static Transfer copy(Transfer transfer) {
        return Transfer.restore(transfer.snapshot());
    }
}
