package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.RecoverUnknownPostingsService.RecoveryRound;
import io.github.egeozdemirr.corebank.transfer.application.port.ActorContext;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalRecoveryCandidates;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalRecoveryCandidates.ReversalRecoveryCandidate;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Posts APPROVED reversals again whose compensating posting ended with an unknown outcome, under the same reversal
 * id, so account-service either finds the earlier reversal posting or makes it now; money never moves back twice
 * (ADR-0009, ADR-0016). Runs in the posting recovery job, as the same system actor, under the correlation id of the
 * request that asked for the reversal.
 */
@Service
public class RecoverUnknownReversalsService {

    private final ReversalRecoveryCandidates candidates;
    private final ReversalRecoveryStep recoveryStep;
    private final ActorContext actorContext;
    private final PostingRecoveryPolicy policy;
    private final Clock clock;

    public RecoverUnknownReversalsService(ReversalRecoveryCandidates candidates, ReversalRecoveryStep recoveryStep,
                                          ActorContext actorContext, PostingRecoveryPolicy policy, Clock clock) {
        this.candidates = candidates;
        this.recoveryStep = recoveryStep;
        this.actorContext = actorContext;
        this.policy = policy;
        this.clock = clock;
    }

    /** One batch; the rest waits for the next run, so a run stays well inside its lock time. */
    public RecoveryRound recoverDueReversals() {
        Instant now = clock.instant();
        List<ReversalRecoveryCandidate> due = candidates.findDue(now.minus(policy.grace()), now,
                policy.batchSize());
        int settled = 0;
        for (ReversalRecoveryCandidate candidate : due) {
            if (recover(candidate)) {
                settled++;
            }
        }
        return new RecoveryRound(due.size(), settled);
    }

    private boolean recover(ReversalRecoveryCandidate candidate) {
        return actorContext.runAs(SystemActor.POSTING_RECOVERY, candidate.correlationId(),
                () -> recoveryStep.recover(candidate));
    }
}
