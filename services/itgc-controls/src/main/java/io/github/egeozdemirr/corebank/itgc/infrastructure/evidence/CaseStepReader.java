package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.application.RecordEvidenceService;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep.CaseConclusion;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep.CaseRoles;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** One step of one of the monitoring's cases: who took it and who has which part afterwards (ADR-0032). */
@Component
class CaseStepReader implements EvidenceReader {

    private final RecordEvidenceService evidence;

    CaseStepReader(RecordEvidenceService evidence) {
        this.evidence = evidence;
    }

    @Override
    public EventCatalog definition() {
        return EventCatalog.AML_CASE_CHANGED_V1;
    }

    @Override
    public EventSource source() {
        return EventSource.CASES;
    }

    @Override
    public void store(EventPosition position, ContractEvent event) {
        CaseRoles roles = new CaseRoles(event.optionalText("assignedTo"), event.optionalText("proposedBy"),
                event.optionalText("closedBy"));
        evidence.record(position, new CaseStep(event.eventId(), event.value("caseId", UUID::fromString),
                event.positiveNumber("version"), event.value("action", CaseAction::valueOf), event.occurredAt(),
                event.actor(), roles,
                new CaseConclusion(event.optionalValue("outcome", CaseOutcome::valueOf),
                        event.optionalText("reasonCode"))));
    }
}
