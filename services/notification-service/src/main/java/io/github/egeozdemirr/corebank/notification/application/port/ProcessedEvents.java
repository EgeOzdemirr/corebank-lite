package io.github.egeozdemirr.corebank.notification.application.port;

import java.time.Instant;
import java.util.UUID;

/**
 * Event ids this consumer has already handled (ADR-0010). Marking an event in the transaction that records its
 * notifications makes a second delivery a no-op.
 */
public interface ProcessedEvents {

    /** Marks the event as processed; returns false if it already was. */
    boolean markProcessed(UUID eventId, Instant processedAt);
}
