package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.sod.SodEvaluation;
import org.springframework.stereotype.Service;

/** ITGC-SOD-01: nobody holds roles the segregation of duties matrix keeps apart (ADR-0033). */
@Service
class SodControl implements ItgcControl {

    private static final ControlId ID = new ControlId("ITGC-SOD-01");
    private static final int VERSION = 1;

    private final SodMatrixInForce inForce;
    private final UserDirectory directory;

    SodControl(SodMatrixInForce inForce, UserDirectory directory) {
        this.inForce = inForce;
        this.directory = directory;
    }

    @Override
    public ControlDefinition definition() {
        return new ControlDefinition(ID, VERSION, "sod-matrix v" + inForce.matrix().version());
    }

    @Override
    public String title() {
        return "Roles that must not meet are held apart";
    }

    @Override
    public Examination examine() {
        return new SodEvaluation(inForce.matrix()).examine(directory.accounts());
    }
}
