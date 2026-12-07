package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import java.time.Instant;

/** Remembers reversal recovery attempts that ended without a definite outcome, and when to try next. */
public interface ReversalRecoveryAttempts {

    void recordUnknownOutcome(ReversalId reversalId, int attempts, Instant attemptedAt, Instant nextAttemptAt);
}
