package io.github.egeozdemirr.corebank.audit.domain.identity;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * How far one of the identity provider's lists has been read.
 *
 * @param lastSeen     the newest event read, also if it was not recorded; null if there was none
 * @param completeAt   when the list was last read to its end; null if never
 * @param recordingOff whether the identity provider was found not to record
 */
public record CollectionPosition(IdentityEventSource source, SeenEvent lastSeen, Instant completeAt,
                                 boolean recordingOff) {

    public CollectionPosition {
        Objects.requireNonNull(source, "source");
    }

    public static CollectionPosition start(IdentityEventSource source) {
        return new CollectionPosition(source, null, null, false);
    }

    /** Where to read on: a little before the last event, because one that began earlier may have been stored later. */
    public Instant readFrom(Duration overlap) {
        Instant known = lastSeen == null ? completeAt : lastSeen.occurredAt();
        return known == null ? Instant.EPOCH : known.minus(overlap);
    }

    /** The event that must still be there; none if the identity provider may have let it expire. */
    public Optional<SeenEvent> expectedSince(Instant oldestKept) {
        return Optional.ofNullable(lastSeen).filter(seen -> seen.occurredAt().isAfter(oldestKept));
    }

    public CollectionPosition seen(IdentityEvent event) {
        return new CollectionPosition(source, new SeenEvent(event.id(), event.occurredAt()), completeAt, recordingOff);
    }

    /** Not while the identity provider records nothing: the end of its list then says nothing about what happened. */
    public CollectionPosition complete(Instant at) {
        return recordingOff ? this : new CollectionPosition(source, lastSeen, at, false);
    }

    public CollectionPosition afterRecordingStopped() {
        return new CollectionPosition(source, lastSeen, completeAt, true);
    }

    /** An event of the list, by id and time. */
    public record SeenEvent(UUID id, Instant occurredAt) {

        public SeenEvent {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }
}
