package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Holds the parties of a posted transfer once (ADR-0010, ADR-0030). The parties and the event's id are written in one
 * transaction, so a redelivered event is recognised and holds nothing again.
 */
@Service
public class HoldPartiesService {

    private final HeldParties heldParties;
    private final ProcessedEvents processedEvents;
    private final Clock clock;

    public HoldPartiesService(HeldParties heldParties, ProcessedEvents processedEvents, Clock clock) {
        this.heldParties = heldParties;
        this.processedEvents = processedEvents;
        this.clock = clock;
    }

    /** @return whether the parties were held now; false for a redelivered event or a transfer held already */
    @Transactional
    public boolean hold(EventId eventId, TransferParties parties) {
        if (processedEvents.isProcessed(eventId)) {
            return false;
        }
        boolean held = heldParties.hold(parties, clock.instant());
        processedEvents.markProcessed(eventId, clock.instant());
        return held;
    }
}
