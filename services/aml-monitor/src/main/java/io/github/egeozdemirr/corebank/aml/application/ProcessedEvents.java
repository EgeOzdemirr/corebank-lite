package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import java.time.Instant;

/** Event ids the alert store has handled, marked in the transaction of their effect (ADR-0010). */
public interface ProcessedEvents {

    boolean isProcessed(EventId eventId);

    void markProcessed(EventId eventId, Instant processedAt);
}
