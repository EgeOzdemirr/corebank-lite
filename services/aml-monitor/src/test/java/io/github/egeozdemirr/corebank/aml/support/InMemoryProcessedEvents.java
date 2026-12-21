package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.application.ProcessedEvents;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The processed_events table in memory, for the plain consumers' services. */
public final class InMemoryProcessedEvents implements ProcessedEvents {

    private final Set<EventId> ids = ConcurrentHashMap.newKeySet();

    @Override
    public boolean isProcessed(EventId eventId) {
        return ids.contains(eventId);
    }

    @Override
    public void markProcessed(EventId eventId, Instant processedAt) {
        ids.add(eventId);
    }

    /** The ids marked so far. */
    public Set<EventId> ids() {
        return Set.copyOf(ids);
    }
}
