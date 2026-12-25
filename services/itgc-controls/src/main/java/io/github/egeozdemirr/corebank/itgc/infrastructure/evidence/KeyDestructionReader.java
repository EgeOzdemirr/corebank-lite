package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.application.RecordEvidenceService;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.retention.Deletion;
import io.github.egeozdemirr.corebank.itgc.domain.retention.RetainedItem;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** A key of a case's evidence pack was destroyed (ADR-0034). */
@Component
class KeyDestructionReader implements EvidenceReader {

    private static final String PART = "part";

    private final RecordEvidenceService evidence;

    KeyDestructionReader(RecordEvidenceService evidence) {
        this.evidence = evidence;
    }

    @Override
    public EventCatalog definition() {
        return EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1;
    }

    @Override
    public EventSource source() {
        return EventSource.DELETIONS;
    }

    @Override
    public void store(EventPosition position, ContractEvent event) {
        evidence.record(position, new Deletion(event.eventId(), destroyedKey(event),
                event.value("caseId", UUID::fromString), event.value("closedAt", Instant::parse),
                event.value("destroyedAt", Instant::parse)));
    }

    /** A pack from before its parts had a key each has one key, which counts as the parties' (ADR-0034). */
    private static RetainedItem destroyedKey(ContractEvent event) {
        if (!event.has(PART)) {
            return RetainedItem.PARTIES_KEY;
        }
        return event.value(PART, Part::valueOf) == Part.NOTES ? RetainedItem.NOTES_KEY : RetainedItem.PARTIES_KEY;
    }

    /** The contract's parts of a pack. */
    private enum Part { NOTES, PARTIES }
}
