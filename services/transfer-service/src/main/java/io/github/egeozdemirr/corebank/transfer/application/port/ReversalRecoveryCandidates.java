package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Finds APPROVED reversals whose compensating posting has to be tried again. */
public interface ReversalRecoveryCandidates {

    /**
     * At most {@code limit} reversals, oldest approval first, that were approved before {@code approvedBefore}, whose
     * next attempt is due at {@code now} and that are not on the review queue.
     */
    List<ReversalRecoveryCandidate> findDue(Instant approvedBefore, Instant now, int limit);

    /**
     * @param correlationId of the request that asked for the reversal
     * @param attemptsMade  recovery attempts so far (the approving request's own attempt is not counted)
     */
    record ReversalRecoveryCandidate(ReversalId reversalId, String correlationId, int attemptsMade) {

        public ReversalRecoveryCandidate {
            Objects.requireNonNull(reversalId, "reversalId");
            Objects.requireNonNull(correlationId, "correlationId");
        }
    }
}
