package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Finds APPROVED transfers whose posting has to be tried again. */
public interface RecoveryCandidates {

    /**
     * At most {@code limit} transfers, oldest approval first, that were approved before {@code approvedBefore}, whose
     * next attempt is due at {@code now} and that are not waiting for a human (transfer review).
     */
    List<RecoveryCandidate> findDue(Instant approvedBefore, Instant now, int limit);

    /**
     * @param correlationId of the creating request, or a new one for transfers stored before it was kept
     * @param attemptsMade  recovery attempts so far (the request's own attempt is not counted)
     */
    record RecoveryCandidate(TransferId transferId, String correlationId, int attemptsMade) {

        public RecoveryCandidate {
            Objects.requireNonNull(transferId, "transferId");
            Objects.requireNonNull(correlationId, "correlationId");
        }
    }
}
