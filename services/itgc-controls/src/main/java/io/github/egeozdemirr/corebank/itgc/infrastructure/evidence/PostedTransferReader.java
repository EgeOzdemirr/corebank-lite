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

/** A posted transfer: who made it and who checked it. */
@Component
class PostedTransferReader implements EvidenceReader {

    private final RecordEvidenceService evidence;

    PostedTransferReader(RecordEvidenceService evidence) {
        this.evidence = evidence;
    }

    @Override
    public EventCatalog definition() {
        return EventCatalog.TRANSFER_POSTED_V1;
    }

    @Override
    public EventSource source() {
        return EventSource.TRANSFERS;
    }

    @Override
    public void store(EventPosition position, ContractEvent event) {
        evidence.record(position, new TransferDecision(event.eventId(), Kind.TRANSFER,
                event.value("transferId", UUID::fromString), event.occurredAt(),
                event.text("makerUserId"), event.optionalText("checkerUserId"),
                new Approval(event.flagIfSaid("approvalRequired"), event.numberIfSaid("approvalPolicyVersion"))));
    }
}
