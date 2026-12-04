package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.time.Instant;

/** Remembers recovery attempts that ended without a definite outcome, and when to try next. */
public interface RecoveryAttempts {

    void recordUnknownOutcome(TransferId transferId, int attempts, Instant attemptedAt, Instant nextAttemptAt);
}
