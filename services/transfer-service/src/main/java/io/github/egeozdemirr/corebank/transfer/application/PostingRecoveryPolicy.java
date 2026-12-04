package io.github.egeozdemirr.corebank.transfer.application;

import java.time.Duration;
import java.util.Objects;

/**
 * How the posting recovery picks and retries transfers (ADR-0005).
 *
 * @param grace       a transfer is retried only this long after its approval, so the request's own attempt (bounded
 *                    by the posting budget) has ended; recovery and request never post at the same time
 * @param batchSize   transfers tried per run
 * @param maxAttempts recovery attempts before the transfer goes to the review queue as RECOVERY_EXHAUSTED
 */
public record PostingRecoveryPolicy(Duration grace, int batchSize, int maxAttempts, RecoveryBackoff backoff) {

    public PostingRecoveryPolicy {
        Objects.requireNonNull(grace, "grace");
        Objects.requireNonNull(backoff, "backoff");
        if (grace.isNegative() || batchSize <= 0 || maxAttempts <= 0) {
            throw new IllegalArgumentException("Recovery needs a non-negative grace, a positive batch size and "
                    + "positive max attempts");
        }
    }

    public boolean isExhausted(int attempts) {
        return attempts >= maxAttempts;
    }
}
