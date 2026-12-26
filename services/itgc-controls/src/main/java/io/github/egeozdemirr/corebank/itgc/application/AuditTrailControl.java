package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import org.springframework.stereotype.Service;

/** ITGC-OPS-02: no record of the audit trail was changed, removed or cut off (ADR-0011, ADR-0033). */
@Service
class AuditTrailControl implements ItgcControl {

    private static final ControlDefinition DEFINITION =
            new ControlDefinition(new ControlId("ITGC-OPS-02"), 1, "audit hash chain");

    private final AuditChain chain;

    AuditTrailControl(AuditChain chain) {
        this.chain = chain;
    }

    @Override
    public ControlDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String title() {
        return "The audit trail holds";
    }

    @Override
    public Examination examine() {
        return chain.verify().examine();
    }
}
