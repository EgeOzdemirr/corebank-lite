package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReader;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalRecoveryAttempts;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalRecoveryCandidates.ReversalRecoveryCandidate;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * One recovery attempt for one reversal: post it again under the same reversal id; on another unknown outcome
 * remember the attempt and when to try next, and after the last allowed attempt put the reversal on the review queue.
 * The rules are those of the transfer postings ({@link PostingRecoveryStep}, ADR-0005).
 */
@Service
public class ReversalRecoveryStep {

    private static final Logger LOG = LoggerFactory.getLogger(ReversalRecoveryStep.class);

    private final ReversalReader reversals;
    private final ReversalPostingStep postingStep;
    private final ReversalRecoveryAttempts attempts;
    private final ReversalRecorder recorder;
    private final PostingRecoveryPolicy policy;
    private final Clock clock;

    public ReversalRecoveryStep(ReversalReader reversals, ReversalPostingStep postingStep,
                                ReversalRecoveryAttempts attempts, ReversalRecorder recorder,
                                PostingRecoveryPolicy policy, Clock clock) {
        this.reversals = reversals;
        this.postingStep = postingStep;
        this.attempts = attempts;
        this.recorder = recorder;
        this.policy = policy;
        this.clock = clock;
    }

    /** Returns whether the reversal has a definite outcome now (posted, rejected or flagged for review). */
    public boolean recover(ReversalRecoveryCandidate candidate) {
        TransferReversal reversal = reversals.findById(candidate.reversalId())
                .orElseThrow(() -> new ReversalNotFoundException(candidate.reversalId()));
        if (reversal.status() != ReversalStatus.APPROVED) {
            return true;
        }
        ReversalPostingOutcome outcome = postingStep.attempt(reversal).outcome();
        return !(outcome instanceof ReversalPostingOutcome.Unknown) || recordUnknownOutcome(candidate);
    }

    private boolean recordUnknownOutcome(ReversalRecoveryCandidate candidate) {
        int attemptsMade = candidate.attemptsMade() + 1;
        Instant attemptedAt = clock.instant();
        attempts.recordUnknownOutcome(candidate.reversalId(), attemptsMade, attemptedAt,
                attemptedAt.plus(policy.backoff().delayAfter(attemptsMade)));
        if (!policy.isExhausted(attemptsMade)) {
            return false;
        }
        LOG.error("Reversal needs review, posting outcome still unknown after recovery: reversalId={} postingId={} "
                + "attempts={} errorCode={}", candidate.reversalId(), candidate.reversalId(), attemptsMade,
                ReviewReason.RECOVERY_EXHAUSTED);
        recorder.flagForReview(candidate.reversalId(), ReviewReason.RECOVERY_EXHAUSTED, attemptedAt);
        return true;
    }
}
