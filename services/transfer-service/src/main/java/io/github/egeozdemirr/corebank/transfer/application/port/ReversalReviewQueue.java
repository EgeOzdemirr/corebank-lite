package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.ReviewReason;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import java.time.Instant;

/** Reversals that need a human; automatic recovery skips every reversal listed here. */
public interface ReversalReviewQueue {

    /** Adding the same reversal for the same reason twice keeps one entry. */
    void flag(ReversalId reversalId, ReviewReason reason, Instant detectedAt);
}
