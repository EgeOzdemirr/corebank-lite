package io.github.egeozdemirr.corebank.audit.application.port;

import java.time.Instant;
import java.util.UUID;

/**
 * Event ids this consumer has already handled (ADR-0010). Events are delivered at least once, so the same event can
 * arrive again; marking it in the transaction that records it makes the second delivery a no-op.
 */
public interface ProcessedEvents {

    /** Marks the event as processed; returns false if it already was (another delivery got there first). */
    boolean markProcessed(UUID eventId, Instant processedAt);
}
