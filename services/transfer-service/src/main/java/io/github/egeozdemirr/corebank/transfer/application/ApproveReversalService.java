package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

/** A checker approves a reversal; the compensating posting follows right after the approval is committed. */
@Service
public class ApproveReversalService {

    private final ReversalRecorder recorder;
    private final ReversalPostingStep postingStep;
    private final Clock clock;

    public ApproveReversalService(ReversalRecorder recorder, ReversalPostingStep postingStep, Clock clock) {
        this.recorder = recorder;
        this.postingStep = postingStep;
        this.clock = clock;
    }

    public TransferReversal approve(ReversalDecisionCommand command) {
        Instant now = clock.instant();
        TransferReversal approved = recorder.decide(command, reversal -> reversal.approve(command.checker(), now));
        return postingStep.postIfApproved(approved);
    }
}
