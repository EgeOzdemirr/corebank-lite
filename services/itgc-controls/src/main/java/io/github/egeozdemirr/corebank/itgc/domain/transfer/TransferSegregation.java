package io.github.egeozdemirr.corebank.itgc.domain.transfer;

import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventExamination;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventExamination.TestedEvent;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import java.util.List;

/** Nobody checks what they asked for themselves. */
public final class TransferSegregation {

    private TransferSegregation() {
    }

    public static Examination examine(List<TransferDecision> decisions, List<UntestedEvents> untested) {
        return EventExamination.of(
                decisions.stream().map(decision -> new TestedEvent(decision.asItem(), decision.happenedAt())).toList(),
                decisions.stream().flatMap(decision -> decision.breaches().stream()).toList(), untested);
    }
}
