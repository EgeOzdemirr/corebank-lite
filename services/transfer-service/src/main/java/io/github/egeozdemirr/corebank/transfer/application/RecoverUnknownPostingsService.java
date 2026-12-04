package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.ActorContext;
import io.github.egeozdemirr.corebank.transfer.application.port.RecoveryCandidates;
import io.github.egeozdemirr.corebank.transfer.application.port.RecoveryCandidates.RecoveryCandidate;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Posts APPROVED transfers again whose first posting ended with an unknown outcome, under the same posting id, so
 * account-service either finds the earlier posting or makes it now; money never moves twice (ADR-0004, ADR-0005).
 * Each transfer is tried as the system actor and under the correlation id of the request that created it.
 */
@Service
public class RecoverUnknownPostingsService {

    private final RecoveryCandidates candidates;
    private final PostingRecoveryStep recoveryStep;
    private final ActorContext actorContext;
    private final PostingRecoveryPolicy policy;
    private final Clock clock;

    public RecoverUnknownPostingsService(RecoveryCandidates candidates, PostingRecoveryStep recoveryStep,
                                         ActorContext actorContext, PostingRecoveryPolicy policy, Clock clock) {
        this.candidates = candidates;
        this.recoveryStep = recoveryStep;
        this.actorContext = actorContext;
        this.policy = policy;
        this.clock = clock;
    }

    /** One batch; the rest waits for the next run, so a run stays well inside its lock time. */
    public RecoveryRound recoverDuePostings() {
        Instant now = clock.instant();
        List<RecoveryCandidate> due = candidates.findDue(now.minus(policy.grace()), now, policy.batchSize());
        int settled = 0;
        for (RecoveryCandidate candidate : due) {
            if (recover(candidate)) {
                settled++;
            }
        }
        return new RecoveryRound(due.size(), settled);
    }

    private boolean recover(RecoveryCandidate candidate) {
        return actorContext.runAs(SystemActor.POSTING_RECOVERY, candidate.correlationId(),
                () -> recoveryStep.recover(candidate));
    }

    /** {@code attempted}: transfers tried in this run; {@code settled}: those that have a definite outcome now. */
    public record RecoveryRound(int attempted, int settled) {
    }
}
