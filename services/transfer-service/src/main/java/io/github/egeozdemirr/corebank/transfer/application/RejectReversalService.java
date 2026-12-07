package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import java.time.Clock;
import org.springframework.stereotype.Service;

/** A checker turns a reversal down: REJECTED with REJECTED_BY_CHECKER, and the transfer stays POSTED. */
@Service
public class RejectReversalService {

    private final ReversalRecorder recorder;
    private final Clock clock;

    public RejectReversalService(ReversalRecorder recorder, Clock clock) {
        this.recorder = recorder;
        this.clock = clock;
    }

    public TransferReversal reject(ReversalDecisionCommand command) {
        return recorder.decide(command, reversal -> reversal.reject(command.checker(), clock.instant()));
    }
}
