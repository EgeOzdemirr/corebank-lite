package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import io.github.egeozdemirr.corebank.transfer.domain.exception.InvalidReversalTransitionException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.OriginalCheckerCannotDecideReversalException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.RequesterCannotDecideReversalException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotReversibleException;
import io.github.egeozdemirr.corebank.transfer.domain.policy.ReversalWindow;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferOrder;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferSnapshot;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reversal aggregate (ADR-0016): undoing a posted transfer, always with maker-checker. A reversal moves the full
 * amount back; there are no partial reversals. Every status change goes through {@link ReversalStatus#canMoveTo}, and
 * every step records the event the contracts publish, in the same call.
 *
 * <p>What this aggregate cannot see is checked around it: that the transfer has no other active reversal (the
 * database, PR 10), and that the transfer itself moves to REVERSED when the reversal is posted ({@code
 * Transfer.reverse}). The daily limit is not given back: a REVERSED transfer still counts (ADR-0005).
 */
public final class TransferReversal {

    private final ReversalId id;
    private final TransferId transferId;
    private final TransferOrder order;
    private final UserId originalChecker;
    private final ReversalReason reason;
    private final UserId requester;
    private final List<ReversalEvent> pendingEvents = new ArrayList<>();
    private ReversalStatus status;
    private UserId checker;
    private ReversalTimeline timeline;
    private ReversalRejection rejection;

    private TransferReversal(ReversalSnapshot state) {
        this.id = state.id();
        this.transferId = state.transferId();
        this.order = state.order();
        this.originalChecker = state.originalChecker();
        this.reason = state.reason();
        this.requester = state.requester();
        this.status = state.status();
        this.checker = state.checker();
        this.timeline = state.timeline();
        this.rejection = state.rejection();
    }

    /**
     * Asks to reverse a transfer. Only a POSTED transfer qualifies, so a transfer that is already REVERSED cannot be
     * reversed again (there is no reversal of a reversal), and only within the window after its posting.
     */
    public static TransferReversal request(ReversalId id, TransferSnapshot transfer, ReversalReason reason,
                                           UserId requester, ReversalWindow window, Instant now) {
        Objects.requireNonNull(transfer, "transfer");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(now, "now");
        if (transfer.status() != TransferStatus.POSTED) {
            throw new TransferNotReversibleException(transfer.id(), transfer.status());
        }
        Instant postedAt = transfer.timeline().postedAt()
                .orElseThrow(() -> new IllegalStateException("Posted transfer " + transfer.id() + " has no postedAt"));
        window.requireOpen(transfer.id(), postedAt, now);
        TransferReversal reversal = new TransferReversal(new ReversalSnapshot(id, transfer.id(), transfer.order(),
                transfer.checker(), reason, requester, ReversalStatus.PENDING_APPROVAL, null,
                ReversalTimeline.requestedAt(now), null));
        reversal.pendingEvents.add(new TransferReversalRequested(reversal.details(), now));
        return reversal;
    }

    /** Rebuilds a stored reversal; no business rule is applied. */
    public static TransferReversal restore(ReversalSnapshot stored) {
        return new TransferReversal(stored);
    }

    /** The state persistence stores and readers display; {@link #restore} turns it back into an aggregate. */
    public ReversalSnapshot snapshot() {
        return new ReversalSnapshot(id, transferId, order, originalChecker, reason, requester, status, checker,
                timeline, rejection);
    }

    /** The checker's "yes". The compensating posting follows; its outcome is recorded by {@link #markPosted}. */
    public void approve(UserId approver, Instant now) {
        decide(approver, ReversalStatus.APPROVED);
        moveTo(ReversalStatus.APPROVED);
        checker = approver;
        timeline = timeline.approved(now);
        pendingEvents.add(new TransferReversalApproved(details(), now));
    }

    /** The checker's "no": REJECTED with REJECTED_BY_CHECKER; nothing moves and the transfer stays POSTED. */
    public void reject(UserId rejector, Instant now) {
        decide(rejector, ReversalStatus.REJECTED);
        checker = rejector;
        markRejected(ReversalRejection.REJECTED_BY_CHECKER, now);
    }

    /**
     * account-service definitely refused the compensating posting of an approved reversal, for example because the
     * credited account no longer holds the money. An unknown outcome must not end here: the reversal stays APPROVED
     * and is posted again with the same reversal id.
     */
    public void markRefusedByLedger(ReversalRejection refusal, Instant now) {
        Objects.requireNonNull(refusal, "refusal");
        if (refusal.equals(ReversalRejection.REJECTED_BY_CHECKER)) {
            throw new IllegalArgumentException("A checker's rejection goes through reject, not the ledger's refusal");
        }
        requireStatus(ReversalStatus.APPROVED, ReversalStatus.REJECTED);
        markRejected(refusal, now);
    }

    /** The compensating posting is in the ledger: the full amount went back. */
    public void markPosted(Instant postedAt) {
        moveTo(ReversalStatus.POSTED);
        timeline = timeline.posted(postedAt);
        pendingEvents.add(new TransferReversed(details(), postedAt));
    }

    /** Events recorded since the last call, oldest first; the caller writes them to the outbox. */
    public List<ReversalEvent> pullEvents() {
        List<ReversalEvent> events = List.copyOf(pendingEvents);
        pendingEvents.clear();
        return events;
    }

    /**
     * Segregation of duties for both decisions, checked after the status so the reported reason does not depend on
     * who asks: neither the requester nor the checker of the reversed transfer may decide.
     */
    private void decide(UserId decider, ReversalStatus target) {
        Objects.requireNonNull(decider, "decider");
        requireStatus(ReversalStatus.PENDING_APPROVAL, target);
        if (decider.equals(requester)) {
            throw new RequesterCannotDecideReversalException(id);
        }
        if (decider.equals(originalChecker)) {
            throw new OriginalCheckerCannotDecideReversalException(id);
        }
    }

    private void markRejected(ReversalRejection reasonCode, Instant now) {
        moveTo(ReversalStatus.REJECTED);
        rejection = reasonCode;
        timeline = timeline.rejected(now);
        pendingEvents.add(new TransferReversalRejected(details(), reasonCode, now));
    }

    /** REJECTED is reachable from two statuses, each by its own path; each path names the one it starts from. */
    private void requireStatus(ReversalStatus expected, ReversalStatus target) {
        if (status != expected) {
            throw new InvalidReversalTransitionException(id, status, target);
        }
    }

    private void moveTo(ReversalStatus target) {
        if (!status.canMoveTo(target)) {
            throw new InvalidReversalTransitionException(id, status, target);
        }
        status = target;
    }

    private ReversalDetails details() {
        return new ReversalDetails(id, transferId, order, Optional.ofNullable(originalChecker), reason, requester,
                Optional.ofNullable(checker));
    }

    public ReversalId id() {
        return id;
    }

    public TransferId transferId() {
        return transferId;
    }

    public ReversalStatus status() {
        return status;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TransferReversal reversal && id.equals(reversal.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "TransferReversal[id=" + id + ", transferId=" + transferId + ", status=" + status + "]";
    }
}
