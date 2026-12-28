package io.github.egeozdemirr.corebank.audit.domain.subject;

import java.util.Objects;

/**
 * One build of the subject index (ADR-0039). Records up to {@code backfillUpTo} are filled in from the chain; later
 * ones are indexed when they are appended.
 *
 * @param number         counts the builds from 1
 * @param currentKey     whether its hashes were made with the key the service has now
 * @param rebuildRequest the number of the rebuild it answers to
 * @param filledUpTo     the last record filled in so far
 * @param active         whether it answers searches
 */
public record IndexGeneration(int number, GenerationReason reason, int rulesVersion, boolean currentKey,
                              int rebuildRequest, long backfillUpTo, long filledUpTo, boolean active) {

    public IndexGeneration {
        Objects.requireNonNull(reason, "reason");
    }

    public boolean isFilled() {
        return filledUpTo >= backfillUpTo;
    }
}
