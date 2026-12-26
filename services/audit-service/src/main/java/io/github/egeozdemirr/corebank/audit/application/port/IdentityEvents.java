package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import java.time.Instant;
import java.util.List;

/** Reads what the identity provider recorded; it changes nothing there. */
public interface IdentityEvents {

    /** Whether the identity provider records everything the audit trail needs from this list. */
    boolean areRecorded(IdentityEventSource source);

    /** Up to {@code limit} events from {@code from} on, that moment included, oldest first. */
    List<IdentityEvent> readFrom(IdentityEventSource source, Instant from, int limit);
}
