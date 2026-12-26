package io.github.egeozdemirr.corebank.audit.domain.identity;

import java.time.Instant;
import java.util.Objects;

/**
 * A stretch of time whose events the audit trail does not have and says so.
 *
 * @param from  until when the events are complete; null if none was ever read
 * @param until from when they are complete again; null while they are not
 */
public record MissingEvents(IdentityEventSource source, Reason reason, Instant from, Instant until) {

    public MissingEvents {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(reason, "reason");
    }

    /** Why events are missing. */
    public enum Reason {
        /** The last event read is gone: the list was cleared, or the identity provider made anew. */
        EVENTS_GONE,
        /** Nobody read for longer than the identity provider keeps events. */
        EXPIRED,
        /** The identity provider was told not to record them. */
        RECORDING_OFF
    }
}
