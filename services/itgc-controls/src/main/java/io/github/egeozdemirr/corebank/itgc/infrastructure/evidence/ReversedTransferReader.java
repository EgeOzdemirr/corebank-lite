package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.application.RecordEvidenceService;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision.Approval;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision.Kind;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** A reversed transfer: who asked for the reversal and who checked it (ADR-0009). */
@Component
class ReversedTransferReader implements EvidenceReader {

    private final RecordEvidenceService evidence;

    ReversedTransferReader(RecordEvidenceService evidence) {
        this.evidence = evidence;
    }

    @Override
    public EventCatalog definition() {
        return EventCatalog.TRANSFER_REVERSED_V1;
    }

    @Override
    public EventSource source() {
        return EventSource.TRANSFERS;
    }

    @Override
    public void store(EventPosition position, ContractEvent event) {
        evidence.record(position, new TransferDecision(event.eventId(), Kind.REVERSAL,
                event.value("reversalId", UUID::fromString), event.occurredAt(),
                event.text("reversalRequesterUserId"), event.optionalText("reversalCheckerUserId"),
                Approval.NOT_SAID));
    }
}
