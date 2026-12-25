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

/** The whole record of a case or of a dismissed alert was deleted (ADR-0034). */
@Component
class RecordDeletionReader implements EvidenceReader {

    private final RecordEvidenceService evidence;

    RecordDeletionReader(RecordEvidenceService evidence) {
        this.evidence = evidence;
    }

    @Override
    public EventCatalog definition() {
        return EventCatalog.AML_CASE_RECORD_DELETED_V1;
    }

    @Override
    public EventSource source() {
        return EventSource.DELETIONS;
    }

    @Override
    public void store(EventPosition position, ContractEvent event) {
        DeletedRecord deleted = event.value("recordType", DeletedRecord::valueOf);
        evidence.record(position, new Deletion(event.eventId(), deleted.item,
                event.value(deleted.idField, UUID::fromString), event.value("decidedAt", Instant::parse),
                event.value("deletedAt", Instant::parse)));
    }

    /** The contract's kinds of records, and the field with the id of each. */
    private enum DeletedRecord {
        CASE(RetainedItem.CASE_RECORD, "caseId"),
        DISMISSED_ALERT(RetainedItem.DISMISSAL_RECORD, "alertId");

        private final RetainedItem item;
        private final String idField;

        DeletedRecord(RetainedItem item, String idField) {
            this.item = item;
            this.idField = idField;
        }
    }
}
