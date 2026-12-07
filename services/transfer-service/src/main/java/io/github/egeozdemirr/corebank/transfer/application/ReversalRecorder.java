package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.ReversalEventPublisher;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalLocker;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReader;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReviewQueue;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalWriter;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferLocker;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferWriter;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalAlreadyActiveException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.policy.ReversalWindow;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.time.Instant;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The short database transactions of the reversal lifecycle (ADR-0016). The compensating posting always happens
 * between two of them, never inside one (ADR-0005). Each method writes the business change and its outbox events in
 * one transaction. Where both rows are locked, the transfer is locked before its reversal, so two transactions never
 * wait for each other in opposite order.
 */
@Service
public class ReversalRecorder {

    private final TransferLocker transferLocker;
    private final TransferWriter transferWriter;
    private final ReversalReader reversalReader;
    private final ReversalWriter reversalWriter;
    private final ReversalLocker reversalLocker;
    private final ReversalEventPublisher reversalEventPublisher;
    private final ReversalReviewQueue reviewQueue;
    private final ReversalWindow window;

    public ReversalRecorder(TransferLocker transferLocker, TransferWriter transferWriter,
                            ReversalReader reversalReader, ReversalWriter reversalWriter,
                            ReversalLocker reversalLocker, ReversalEventPublisher reversalEventPublisher,
                            ReversalReviewQueue reviewQueue, ReversalWindow window) {
        this.transferLocker = transferLocker;
        this.transferWriter = transferWriter;
        this.reversalReader = reversalReader;
        this.reversalWriter = reversalWriter;
        this.reversalLocker = reversalLocker;
        this.reversalEventPublisher = reversalEventPublisher;
        this.reviewQueue = reviewQueue;
        this.window = window;
    }

    /**
     * Records a new request under the transfer's row lock, so two requests for one transfer run one after the other
     * and the second finds the first active. The transfer's own rules (POSTED, window) are reported before an active
     * reversal; the database's unique index stays the last guard.
     */
    @Transactional
    public TransferReversal recordRequest(RequestReversalCommand command, Instant now) {
        Transfer transfer = transferLocker.lockById(command.transferId())
                .orElseThrow(() -> new TransferNotFoundException(command.transferId()));
        TransferReversal reversal = TransferReversal.request(ReversalId.newId(), transfer.snapshot(),
                command.reason(), command.requester(), window, now);
        if (reversalReader.hasActiveReversal(transfer.id())) {
            throw new ReversalAlreadyActiveException(transfer.id());
        }
        reversalWriter.add(reversal, command.idempotencyKey());
        publish(reversal);
        return reversal;
    }

    /** Applies a checker's decision under the reversal's row lock; a reversal of another transfer is not found. */
    @Transactional
    public TransferReversal decide(ReversalDecisionCommand command, Consumer<TransferReversal> decision) {
        TransferReversal reversal = reversalLocker.lockById(command.reversalId())
                .filter(found -> found.transferId().equals(command.transferId()))
                .orElseThrow(() -> new ReversalNotFoundException(command.reversalId()));
        decision.accept(reversal);
        save(reversal);
        return reversal;
    }

    /**
     * Records a definite posting result: the reversal POSTED and its transfer REVERSED together, or the reversal
     * REJECTED by the ledger with the transfer left POSTED. A reversal that is no longer APPROVED already has its
     * result, recorded by the other of request and recovery; it is returned unchanged.
     */
    @Transactional
    public TransferReversal recordPosting(ReversalId reversalId, TransferId transferId,
                                          ReversalPostingOutcome outcome, Instant now) {
        Transfer transfer = transferLocker.lockById(transferId)
                .orElseThrow(() -> new TransferNotFoundException(transferId));
        TransferReversal reversal = reversalLocker.lockById(reversalId)
                .orElseThrow(() -> new ReversalNotFoundException(reversalId));
        if (reversal.status() != ReversalStatus.APPROVED) {
            return reversal;
        }
        switch (outcome) {
            case ReversalPostingOutcome.Posted posted -> {
                reversal.markPosted(posted.postedAt());
                // The transfer publishes nothing itself here: TransferReversed is the reversal's event (ADR-0016).
                transfer.reverse(posted.postedAt());
                transferWriter.update(transfer);
            }
            case ReversalPostingOutcome.Refused refused -> reversal.markRefusedByLedger(refused.reason(), now);
            default -> throw new IllegalArgumentException("Only a definite reversal outcome is recorded: " + outcome);
        }
        save(reversal);
        return reversal;
    }

    @Transactional
    public void flagForReview(ReversalId reversalId, ReviewReason reason, Instant now) {
        reviewQueue.flag(reversalId, reason, now);
    }

    private void save(TransferReversal reversal) {
        reversalWriter.update(reversal);
        publish(reversal);
    }

    private void publish(TransferReversal reversal) {
        reversal.pullEvents().forEach(reversalEventPublisher::publish);
    }
}
