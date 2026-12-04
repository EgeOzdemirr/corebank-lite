package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.LedgerPostingGateway;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Posts an APPROVED transfer and records what definitely happened. Log lines carry identifiers and codes only (the
 * posting id is the transfer id, ADR-0004), never IBANs or names. The call runs outside any transaction. An
 * unknown outcome changes nothing: the transfer stays APPROVED with its limit reserved and is retried later with the
 * same posting id by {@link RecoverUnknownPostingsService}. A posting id conflict is a bug: it is flagged for review
 * and never retried.
 */
@Service
public class TransferPostingStep {

    private static final Logger LOG = LoggerFactory.getLogger(TransferPostingStep.class);

    private final LedgerPostingGateway postingGateway;
    private final TransferRecorder recorder;
    private final Clock clock;

    public TransferPostingStep(LedgerPostingGateway postingGateway, TransferRecorder recorder, Clock clock) {
        this.postingGateway = postingGateway;
        this.recorder = recorder;
        this.clock = clock;
    }

    public Transfer postIfApproved(Transfer transfer) {
        if (transfer.status() != TransferStatus.APPROVED) {
            return transfer;
        }
        return attempt(transfer).transfer();
    }

    /**
     * One posting attempt for an APPROVED transfer, by the request that approved it or by the recovery job. Returns
     * the transfer as recorded afterwards together with the outcome, so the caller can react to an unknown one.
     */
    public PostingAttempt attempt(Transfer approved) {
        if (approved.status() != TransferStatus.APPROVED) {
            throw new IllegalArgumentException("Only an APPROVED transfer is posted: " + approved.id());
        }
        PostingOutcome outcome = postingGateway.post(approved.id(), approved.order());
        Transfer recorded = switch (outcome) {
            case PostingOutcome.Posted posted -> recorder.recordPosting(approved.id(), posted, clock.instant());
            case PostingOutcome.Rejected rejected -> recorder.recordPosting(approved.id(), rejected, clock.instant());
            case PostingOutcome.Unknown unknown -> {
                LOG.warn("Transfer stays APPROVED, posting outcome unknown: transferId={} postingId={} status={} "
                        + "cause={}", approved.id(), approved.id(), approved.status(), unknown.cause());
                yield approved;
            }
            case PostingOutcome.IdConflict conflict -> {
                LOG.error("Transfer needs review, posting id taken by a different posting, not retried: "
                        + "transferId={} postingId={} status={} errorCode={}", approved.id(), approved.id(),
                        approved.status(), ReviewReason.POSTING_ID_CONFLICT);
                recorder.flagForReview(approved.id(), ReviewReason.POSTING_ID_CONFLICT, clock.instant());
                yield approved;
            }
        };
        return new PostingAttempt(recorded, outcome);
    }

    /** The transfer as recorded after the attempt, and what the attempt led to. */
    public record PostingAttempt(Transfer transfer, PostingOutcome outcome) {
    }
}
