package io.github.egeozdemirr.corebank.transfer.domain.policy;

import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalWindowClosedException;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * How long after its posting a transfer may still be reversed (ADR-0016; 30 days by configuration). The last
 * instant of the window still counts. Older cases are a manual, legal process outside the system, like money that was
 * already spent (ADR-0009).
 */
public record ReversalWindow(Duration length) {

    public ReversalWindow {
        Objects.requireNonNull(length, "length");
        if (length.isNegative() || length.isZero()) {
            throw new IllegalArgumentException("The reversal window must be positive");
        }
    }

    public void requireOpen(TransferId transferId, Instant postedAt, Instant now) {
        if (now.isAfter(postedAt.plus(length))) {
            throw new ReversalWindowClosedException(transferId, length);
        }
    }
}
