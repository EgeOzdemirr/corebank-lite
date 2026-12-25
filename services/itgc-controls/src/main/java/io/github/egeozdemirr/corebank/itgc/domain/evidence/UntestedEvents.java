package io.github.egeozdemirr.corebank.itgc.domain.evidence;

import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Events of the population that no test could look at. An auditor treats an item that cannot be tested as a deviation
 * (ISA 530), and so do the controls: leaving it out would make a population look clean that nobody has seen whole.
 *
 * @param last        the last of the events, and when it, or the event after it, was recorded
 * @param firstOffset the first of the events
 */
public record UntestedEvents(EventPosition last, long firstOffset, Cause cause) {

    public static final String NOT_TESTED = "EVENT_NOT_TESTED";

    /** Why nobody could look at them. */
    public enum Cause {
        /** Not what its topic's contract says. The event is in the dead-letter topic. */
        NOT_READABLE,
        /** Kafka deleted them at the end of their retention before this service had read them. */
        DELETED_UNREAD
    }

    public UntestedEvents {
        Objects.requireNonNull(last, "last");
        Objects.requireNonNull(cause, "cause");
        if (firstOffset < 0 || firstOffset > last.offset()) {
            throw new IllegalArgumentException("not a range of offsets: " + firstOffset + " to " + last.offset());
        }
    }

    /** They happened then or earlier. */
    Instant at() {
        return last.recordedAt();
    }

    Finding asFinding() {
        return new Finding(NOT_TESTED, subject(), cause.name());
    }

    ExaminedItem asItem() {
        return new ExaminedItem(subject(), Map.of("tested", "false", "cause", cause.name(),
                "events", Long.toString(last.offset() - firstOffset + 1)));
    }

    /** With the time, since a topic that was created again counts from zero again. */
    Subject subject() {
        String place = last.topic() + "/" + last.partition();
        return new Subject(place + "/" + firstOffset + "@" + at(),
                place + " offsets " + firstOffset + " to " + last.offset());
    }
}
