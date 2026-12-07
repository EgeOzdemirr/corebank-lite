package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.LedgerReversalGateway;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Posts the compensating posting of an APPROVED reversal and records what definitely happened. The call runs outside
 * any transaction. Log lines carry identifiers and codes only; the posting id is the reversal id (ADR-0009). An
 * unknown outcome changes nothing: the reversal stays APPROVED and is retried by {@link RecoverUnknownReversalsService}
 * with the same id. A taken id or an already reversed transfer is flagged for review and never retried.
 */
@Service
public class ReversalPostingStep {

    private static final Logger LOG = LoggerFactory.getLogger(ReversalPostingStep.class);

    private final LedgerReversalGateway reversalGateway;
    private final ReversalRecorder recorder;
    private final Clock clock;

    public ReversalPostingStep(LedgerReversalGateway reversalGateway, ReversalRecorder recorder, Clock clock) {
        this.reversalGateway = reversalGateway;
        this.recorder = recorder;
        this.clock = clock;
    }

    public TransferReversal postIfApproved(TransferReversal reversal) {
        if (reversal.status() != ReversalStatus.APPROVED) {
            return reversal;
        }
        return attempt(reversal).reversal();
    }

    /**
     * One posting attempt for an APPROVED reversal, by the approving request or by the recovery job. Returns the
     * reversal as recorded afterwards together with the outcome, so the caller can react to an unknown one.
     */
    public ReversalAttempt attempt(TransferReversal approved) {
        if (approved.status() != ReversalStatus.APPROVED) {
            throw new IllegalArgumentException("Only an APPROVED reversal is posted: " + approved.id());
        }
        ReversalPostingOutcome outcome = reversalGateway.reverse(approved.id(), approved.transferId());
        TransferReversal recorded = switch (outcome) {
            case ReversalPostingOutcome.Posted posted -> record(approved, posted);
            case ReversalPostingOutcome.Refused refused -> record(approved, refused);
            case ReversalPostingOutcome.Unknown unknown -> {
                LOG.warn("Reversal stays APPROVED, posting outcome unknown: reversalId={} transferId={} postingId={} "
                        + "cause={}", approved.id(), approved.transferId(), approved.id(), unknown.cause());
                yield approved;
            }
            case ReversalPostingOutcome.IdConflict conflict -> flag(approved, ReviewReason.POSTING_ID_CONFLICT);
            case ReversalPostingOutcome.AlreadyReversed reversed ->
                    flag(approved, ReviewReason.POSTING_ALREADY_REVERSED);
        };
        return new ReversalAttempt(recorded, outcome);
    }

    private TransferReversal record(TransferReversal approved, ReversalPostingOutcome outcome) {
        return recorder.recordPosting(approved.id(), approved.transferId(), outcome, clock.instant());
    }

    private TransferReversal flag(TransferReversal approved, ReviewReason reason) {
        LOG.error("Reversal needs review, not retried: reversalId={} transferId={} postingId={} errorCode={}",
                approved.id(), approved.transferId(), approved.id(), reason);
        recorder.flagForReview(approved.id(), reason, clock.instant());
        return approved;
    }

    /** The reversal as recorded after the attempt, and what the attempt led to. */
    public record ReversalAttempt(TransferReversal reversal, ReversalPostingOutcome outcome) {
    }
}
