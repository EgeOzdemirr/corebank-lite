package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.retention.AlertTriage;
import io.github.egeozdemirr.corebank.itgc.domain.retention.Deletion;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps what the controls test about each event, together with how far its topic was read (ADR-0010, ADR-0033). An
 * event delivered again changes nothing: its evidence is stored once, by the event's id.
 */
@Service
public class RecordEvidenceService {

    private final EventLedger ledger;
    private final TransferDecisions decisions;
    private final CaseSteps caseSteps;
    private final AlertTriages triages;
    private final Deletions deletions;

    RecordEvidenceService(EventLedger ledger, TransferDecisions decisions, CaseSteps caseSteps,
                          AlertTriages triages, Deletions deletions) {
        this.ledger = ledger;
        this.decisions = decisions;
        this.caseSteps = caseSteps;
        this.triages = triages;
        this.deletions = deletions;
    }

    @Transactional
    public void record(EventPosition position, TransferDecision decision) {
        advance(position);
        decisions.add(decision);
    }

    @Transactional
    public void record(EventPosition position, CaseStep step) {
        advance(position);
        caseSteps.add(step);
    }

    @Transactional
    public void record(EventPosition position, AlertTriage triage) {
        advance(position);
        triages.add(triage);
    }

    @Transactional
    public void record(EventPosition position, Deletion deletion) {
        advance(position);
        deletions.add(deletion);
    }

    /** The event is not what its contract says; no test can look at it. */
    @Transactional
    public void recordUnreadable(EventPosition position) {
        advance(position);
        ledger.addUntested(position.unreadable());
    }

    /**
     * Offsets have no holes, so a skipped one is an event Kafka deleted before it was read. A smaller one is a
     * delivery again, or a topic that was created again.
     */
    private void advance(EventPosition position) {
        long expected = ledger.nextOffset(position);
        if (position.offset() > expected) {
            ledger.addUntested(position.missingSince(expected));
        }
        ledger.moveBehind(position);
    }
}
