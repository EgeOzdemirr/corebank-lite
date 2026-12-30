package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditIndexCheck;
import org.springframework.stereotype.Service;

/**
 * ITGC-OPS-02: no record of the audit trail was changed, removed or cut off (ADR-0011, ADR-0033), and its index by
 * subject finds every record it should and no other (ADR-0039). Version 1 tested the chain only.
 */
@Service
class AuditTrailControl implements ItgcControl {

    static final ControlId ID = new ControlId("ITGC-OPS-02");
    private static final ControlDefinition DEFINITION =
            new ControlDefinition(ID, 2, "audit hash chain and its index by subject");

    private final AuditChain chain;
    private final AuditSubjectIndex index;

    AuditTrailControl(AuditChain chain, AuditSubjectIndex index) {
        this.chain = chain;
        this.index = index;
    }

    @Override
    public ControlDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String title() {
        return "The audit trail holds";
    }

    /** An index that agrees with a chain that does not hold proves nothing, so only a sound chain is a measure. */
    @Override
    public Examination examine() {
        Examination chainExamination = chain.verify().examine();
        return chainExamination.findings().isEmpty()
                ? withIndex(chainExamination)
                : withoutIndex(chainExamination, UnavailableReason.NOT_RECORDED);
    }

    /** What the chain's own check found stands, whether or not the index can be checked. */
    private Examination withIndex(Examination chainExamination) {
        try {
            return index.verify().addTo(chainExamination);
        } catch (SourceUnavailableException unavailable) {
            return withoutIndex(chainExamination, unavailable.reason());
        }
    }

    private static Examination withoutIndex(Examination chainExamination, UnavailableReason reason) {
        return new Examination(chainExamination.population(), chainExamination.findings(),
                AuditIndexCheck.unanswered(reason), chainExamination.evidence());
    }
}
