package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.RecoveryAttempts;
import io.github.egeozdemirr.corebank.transfer.application.port.RecoveryCandidates.RecoveryCandidate;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferReader;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * One recovery attempt for one transfer: post it again under the same posting id; on another unknown outcome remember
 * the attempt and when to try next, and after the last allowed attempt put the transfer on the review queue.
 */
@Service
public class PostingRecoveryStep {

    private static final Logger LOG = LoggerFactory.getLogger(PostingRecoveryStep.class);

    private final TransferReader transfers;
    private final TransferPostingStep postingStep;
    private final RecoveryAttempts attempts;
    private final TransferRecorder recorder;
    private final PostingRecoveryPolicy policy;
    private final Clock clock;

    public PostingRecoveryStep(TransferReader transfers, TransferPostingStep postingStep, RecoveryAttempts attempts,
                               TransferRecorder recorder, PostingRecoveryPolicy policy, Clock clock) {
        this.transfers = transfers;
        this.postingStep = postingStep;
        this.attempts = attempts;
        this.recorder = recorder;
        this.policy = policy;
        this.clock = clock;
    }

    /** Returns whether the transfer has a definite outcome now (posted, failed or flagged for review). */
    public boolean recover(RecoveryCandidate candidate) {
        Transfer transfer = transfers.findById(candidate.transferId())
                .orElseThrow(() -> new TransferNotFoundException(candidate.transferId()));
        if (transfer.status() != TransferStatus.APPROVED) {
            return true;
        }
        PostingOutcome outcome = postingStep.attempt(transfer).outcome();
        if (outcome instanceof PostingOutcome.Unknown) {
            return recordUnknownOutcome(candidate);
        }
        return true;
    }

    private boolean recordUnknownOutcome(RecoveryCandidate candidate) {
        int attemptsMade = candidate.attemptsMade() + 1;
        Instant attemptedAt = clock.instant();
        attempts.recordUnknownOutcome(candidate.transferId(), attemptsMade, attemptedAt,
                attemptedAt.plus(policy.backoff().delayAfter(attemptsMade)));
        if (!policy.isExhausted(attemptsMade)) {
            return false;
        }
        LOG.error("Transfer needs review, posting outcome still unknown after recovery: transferId={} postingId={} "
                + "attempts={} errorCode={}", candidate.transferId(), candidate.transferId(), attemptsMade,
                ReviewReason.RECOVERY_EXHAUSTED);
        recorder.flagForReview(candidate.transferId(), ReviewReason.RECOVERY_EXHAUSTED, attemptedAt);
        return true;
    }
}
