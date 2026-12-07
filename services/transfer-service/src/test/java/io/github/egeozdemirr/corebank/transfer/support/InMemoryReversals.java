package io.github.egeozdemirr.corebank.transfer.support;

import io.github.egeozdemirr.corebank.transfer.application.DuplicateIdempotencyKeyException;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.PageQuery;
import io.github.egeozdemirr.corebank.transfer.application.PageResult;
import io.github.egeozdemirr.corebank.transfer.application.ReviewReason;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalEventPublisher;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalListing;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalLocker;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReader;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalRecoveryAttempts;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalRecoveryCandidates;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReviewQueue;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalWriter;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalAlreadyActiveException;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalEvent;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Fake of every reversal persistence port, with the same contracts as the real adapters: stored reversals are copies
 * (changes count only after {@link #update}), one active reversal per transfer and one reversal per requester and
 * idempotency key, like the database's unique indexes.
 */
public final class InMemoryReversals implements ReversalReader, ReversalListing, ReversalWriter, ReversalLocker,
        ReversalEventPublisher, ReversalReviewQueue, ReversalRecoveryCandidates, ReversalRecoveryAttempts {

    private final Map<ReversalId, TransferReversal> reversals = new HashMap<>();
    private final Map<String, ReversalId> idempotencyKeys = new HashMap<>();
    private final List<ReversalEvent> publishedEvents = new ArrayList<>();
    private final Map<ReversalId, ReviewReason> reviewReasons = new HashMap<>();
    private final Map<ReversalId, RecoveryAttempt> recoveryAttempts = new HashMap<>();

    @Override
    public Optional<TransferReversal> findById(ReversalId reversalId) {
        return Optional.ofNullable(reversals.get(reversalId)).map(InMemoryReversals::copy);
    }

    @Override
    public Optional<TransferReversal> lockById(ReversalId reversalId) {
        return findById(reversalId);
    }

    @Override
    public PageResult<TransferReversal> list(Optional<ReversalStatus> status, PageQuery page) {
        List<TransferReversal> matching = reversals.values().stream()
                .filter(reversal -> status.map(reversal.status()::equals).orElse(true))
                .sorted(Comparator.comparing(
                                (TransferReversal reversal) -> reversal.snapshot().timeline().requestedAt())
                        .thenComparing(reversal -> reversal.id().value()).reversed())
                .toList();
        List<TransferReversal> onPage = matching.stream().skip((long) page.page() * page.size()).limit(page.size())
                .map(InMemoryReversals::copy).toList();
        return new PageResult<>(onPage, page.page(), page.size(), matching.size());
    }

    @Override
    public Optional<TransferReversal> findByIdempotencyKey(UserId requester, IdempotencyKey idempotencyKey) {
        return Optional.ofNullable(idempotencyKeys.get(requester + "/" + idempotencyKey)).flatMap(this::findById);
    }

    @Override
    public boolean hasActiveReversal(TransferId transferId) {
        return reversals.values().stream()
                .anyMatch(reversal -> reversal.transferId().equals(transferId) && reversal.status().isActive());
    }

    @Override
    public void add(TransferReversal reversal, IdempotencyKey idempotencyKey) {
        String requesterKey = reversal.snapshot().requester() + "/" + idempotencyKey;
        if (idempotencyKeys.containsKey(requesterKey)) {
            throw new DuplicateIdempotencyKeyException(new IllegalStateException("duplicate key in fake"));
        }
        if (hasActiveReversal(reversal.transferId())) {
            throw new ReversalAlreadyActiveException(reversal.transferId());
        }
        idempotencyKeys.put(requesterKey, reversal.id());
        reversals.put(reversal.id(), copy(reversal));
    }

    @Override
    public void update(TransferReversal reversal) {
        reversals.put(reversal.id(), copy(reversal));
    }

    @Override
    public void publish(ReversalEvent event) {
        publishedEvents.add(event);
    }

    @Override
    public void flag(ReversalId reversalId, ReviewReason reason, Instant detectedAt) {
        reviewReasons.put(reversalId, reason);
    }

    /** Like the real store: APPROVED, approved before the grace ended, due, and not on the review queue. */
    @Override
    public List<ReversalRecoveryCandidate> findDue(Instant approvedBefore, Instant now, int limit) {
        return reversals.values().stream()
                .filter(reversal -> reversal.status() == ReversalStatus.APPROVED)
                .filter(reversal -> !approvedAt(reversal).isAfter(approvedBefore))
                .filter(reversal -> !reviewReasons.containsKey(reversal.id()))
                .filter(reversal -> isDue(reversal.id(), now))
                .sorted(Comparator.comparing(InMemoryReversals::approvedAt))
                .limit(limit)
                .map(reversal -> new ReversalRecoveryCandidate(reversal.id(), correlationIdOf(reversal.id()),
                        recoveryAttemptsOf(reversal.id())))
                .toList();
    }

    @Override
    public void recordUnknownOutcome(ReversalId reversalId, int attempts, Instant attemptedAt,
                                     Instant nextAttemptAt) {
        recoveryAttempts.put(reversalId, new RecoveryAttempt(attempts, nextAttemptAt));
    }

    public static String correlationIdOf(ReversalId reversalId) {
        return "trace-" + reversalId;
    }

    public TransferReversal stored(ReversalId reversalId) {
        return copy(reversals.get(reversalId));
    }

    public int storedCount() {
        return reversals.size();
    }

    public List<ReversalEvent> publishedEvents() {
        return List.copyOf(publishedEvents);
    }

    public Optional<ReviewReason> reviewReasonOf(ReversalId reversalId) {
        return Optional.ofNullable(reviewReasons.get(reversalId));
    }

    public int recoveryAttemptsOf(ReversalId reversalId) {
        return Optional.ofNullable(recoveryAttempts.get(reversalId)).map(RecoveryAttempt::attempts).orElse(0);
    }

    private boolean isDue(ReversalId reversalId, Instant now) {
        return Optional.ofNullable(recoveryAttempts.get(reversalId))
                .map(attempt -> !attempt.nextAttemptAt().isAfter(now))
                .orElse(true);
    }

    private static Instant approvedAt(TransferReversal reversal) {
        return reversal.snapshot().timeline().approved().orElseThrow();
    }

    private static TransferReversal copy(TransferReversal reversal) {
        return TransferReversal.restore(reversal.snapshot());
    }

    private record RecoveryAttempt(int attempts, Instant nextAttemptAt) {
    }
}
