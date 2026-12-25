package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.application.RecordEvidenceService;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.retention.AlertTriage;
import io.github.egeozdemirr.corebank.itgc.domain.retention.AlertTriage.Verdict;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** A decision about an alert outside a case: a dismissal or its review (ADR-0032). */
@Component
class AlertTriageReader implements EvidenceReader {

    private final RecordEvidenceService evidence;

    AlertTriageReader(RecordEvidenceService evidence) {
        this.evidence = evidence;
    }

    @Override
    public EventCatalog definition() {
        return EventCatalog.AML_ALERT_TRIAGED_V1;
    }

    @Override
    public EventSource source() {
        return EventSource.ALERT_TRIAGE;
    }

    @Override
    public void store(EventPosition position, ContractEvent event) {
        evidence.record(position, new AlertTriage(event.eventId(), event.value("alertId", UUID::fromString),
                event.value("decision", Verdict::valueOf), event.flag("sampledForReview"),
                event.value("dismissedAt", Instant::parse), event.optionalValue("reviewedAt", Instant::parse)));
    }
}
