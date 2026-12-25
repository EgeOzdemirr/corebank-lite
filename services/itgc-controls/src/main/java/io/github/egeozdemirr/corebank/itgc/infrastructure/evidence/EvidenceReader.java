package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;

/** Takes from one type of event what a control tests. A further type is a further implementation. */
interface EvidenceReader {

    EventCatalog definition();

    EventSource source();

    /** @throws InvalidEventException if the event is not what its contract says */
    void store(EventPosition position, ContractEvent event);
}
