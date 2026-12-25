package io.github.egeozdemirr.corebank.itgc.domain.retention;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * What the monitoring says it deleted.
 *
 * @param subjectId        the case or the alert
 * @param claimedDecidedAt when the decision was, as the deletion says; never what its period is calculated from
 */
public record Deletion(UUID eventId, RetainedItem item, UUID subjectId, Instant claimedDecidedAt, Instant deletedAt) {

    public Deletion {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(subjectId, "subjectId");
        Objects.requireNonNull(claimedDecidedAt, "claimedDecidedAt");
        Objects.requireNonNull(deletedAt, "deletedAt");
    }
}
