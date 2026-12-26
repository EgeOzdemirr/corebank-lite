package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseClosures;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import org.springframework.stereotype.Service;

/** ITGC-APP-02: every case was closed for a reason, by somebody who had no other part in it (ADR-0032, ADR-0033). */
@Service
class CaseClosureControl implements ItgcControl {

    private static final ControlDefinition DEFINITION =
            new ControlDefinition(new ControlId("ITGC-APP-02"), 1, "steps of the monitoring's cases");

    private final EventReading reading;
    private final EventLedger ledger;
    private final CaseSteps steps;

    CaseClosureControl(EventReading reading, EventLedger ledger, CaseSteps steps) {
        this.reading = reading;
        this.ledger = ledger;
        this.steps = steps;
    }

    @Override
    public ControlDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String title() {
        return "A second person decided on every case closure";
    }

    @Override
    public Examination examine() {
        reading.requireReadToTheEnd(EventSource.CASES);
        return CaseClosures.examine(steps.all(), ledger.untested(EventSource.CASES));
    }
}
