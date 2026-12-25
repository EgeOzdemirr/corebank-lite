package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferSegregation;
import org.springframework.stereotype.Service;

/** ITGC-APP-01: whatever needs a second person had one, who was not the one who asked for it (ADR-0033). */
@Service
class TransferSegregationControl implements ItgcControl {

    private static final ControlDefinition DEFINITION =
            new ControlDefinition(new ControlId("ITGC-APP-01"), 2, "posted and reversed transfers");

    private final EventReading reading;
    private final EventLedger ledger;
    private final TransferDecisions decisions;

    TransferSegregationControl(EventReading reading, EventLedger ledger, TransferDecisions decisions) {
        this.reading = reading;
        this.ledger = ledger;
        this.decisions = decisions;
    }

    @Override
    public ControlDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String title() {
        return "A second person decided on every transfer that needs one";
    }

    @Override
    public Examination examine() {
        reading.requireReadToTheEnd(EventSource.TRANSFERS);
        return TransferSegregation.examine(decisions.all(), ledger.untested(EventSource.TRANSFERS));
    }
}
