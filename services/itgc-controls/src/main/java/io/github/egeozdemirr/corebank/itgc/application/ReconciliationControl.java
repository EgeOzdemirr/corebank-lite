package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.operations.ReconciliationPolicy;
import java.time.Clock;
import org.springframework.stereotype.Service;

/** ITGC-OPS-01: balances and ledger were compared lately and agree (ADR-0033). */
@Service
class ReconciliationControl implements ItgcControl {

    private static final ControlId ID = new ControlId("ITGC-OPS-01");
    private static final int VERSION = 1;

    private final ReconciliationPolicy policy;
    private final ReconciliationRuns runs;
    private final Clock clock;

    ReconciliationControl(ReconciliationPolicy policy, ReconciliationRuns runs, Clock clock) {
        this.policy = policy;
        this.runs = runs;
        this.clock = clock;
    }

    @Override
    public ControlDefinition definition() {
        return new ControlDefinition(ID, VERSION, "reconciliation within " + policy.within());
    }

    @Override
    public String title() {
        return "The ledger is reconciled in time";
    }

    @Override
    public Examination examine() {
        return policy.examine(runs.all(), clock.instant());
    }
}
