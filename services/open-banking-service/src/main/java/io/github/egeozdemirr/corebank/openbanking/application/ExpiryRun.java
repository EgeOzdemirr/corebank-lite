package io.github.egeozdemirr.corebank.openbanking.application;

import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * How an expiry run went: items expired, and items that changed while the run read them, which are left to that
 * change (an answer of the customer, or the next run if they are still due).
 */
public record ExpiryRun(int expired, int changedMeanwhile) {

    /** What happened to one item the run read as due. */
    enum Outcome {
        EXPIRED,
        /** It was answered after the run read it. */
        NO_LONGER_DUE,
        /** It changed between being read and being stored. */
        CHANGED_MEANWHILE
    }

    /**
     * Expires the items due, a batch at a time, each through {@code expire} in its own transaction, until a batch
     * comes back short or expires nothing: such a batch would come back unchanged, so stopping keeps the run finite.
     */
    static <I> ExpiryRun expireDue(int batchSize, IntFunction<List<I>> dueBatch, Function<I, Outcome> expire) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive: " + batchSize);
        }
        int expired = 0;
        int changedMeanwhile = 0;
        List<I> batch;
        int expiredInBatch;
        do {
            batch = dueBatch.apply(batchSize);
            expiredInBatch = 0;
            for (I item : batch) {
                Outcome outcome = expire.apply(item);
                // NO_LONGER_DUE: the customer answered it meanwhile, nothing to count.
                if (outcome == Outcome.EXPIRED) {
                    expiredInBatch++;
                } else if (outcome == Outcome.CHANGED_MEANWHILE) {
                    changedMeanwhile++;
                }
            }
            expired += expiredInBatch;
        } while (batch.size() == batchSize && expiredInBatch > 0);
        return new ExpiryRun(expired, changedMeanwhile);
    }
}
