package io.github.egeozdemirr.corebank.itgc.domain.evidence;

import java.time.Instant;
import java.util.Objects;

/** Where an event stands in its topic, and when it got there. A partition's offsets have no holes. */
public record EventPosition(EventSource source, String topic, int partition, long offset, Instant recordedAt) {

    public EventPosition {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(recordedAt, "recordedAt");
    }

    /** The one event at this position. */
    public UntestedEvents unreadable() {
        return new UntestedEvents(this, offset, UntestedEvents.Cause.NOT_READABLE);
    }

    /** The events from an offset up to the one before this. */
    public UntestedEvents missingSince(long firstOffset) {
        return new UntestedEvents(new EventPosition(source, topic, partition, offset - 1, recordedAt), firstOffset,
                UntestedEvents.Cause.DELETED_UNREAD);
    }
}
