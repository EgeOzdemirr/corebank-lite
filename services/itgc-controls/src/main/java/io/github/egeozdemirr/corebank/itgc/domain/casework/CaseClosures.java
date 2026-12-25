package io.github.egeozdemirr.corebank.itgc.domain.casework;

import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventExamination;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventExamination.TestedEvent;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Every closure of a case was approved, for a reason, by somebody who had no other part in the case (ADR-0032). */
public final class CaseClosures {

    private CaseClosures() {
    }

    /** The population is the closures; the other steps say who worked on the cases. */
    public static Examination examine(List<CaseStep> steps, List<UntestedEvents> untested) {
        Map<UUID, List<CaseStep>> byCase = steps.stream().collect(Collectors.groupingBy(CaseStep::caseId));
        List<CaseClosure> closures = steps.stream().filter(step -> step.action() == CaseAction.CLOSED)
                .map(closing -> new CaseClosure(closing, byCase.get(closing.caseId()).stream()
                        .filter(step -> step.number() < closing.number()).toList())).toList();
        return EventExamination.of(closures.stream()
                        .map(closure -> new TestedEvent(closure.asItem(), closure.closing().happenedAt())).toList(),
                closures.stream().flatMap(closure -> closure.breaches().stream()).toList(), untested);
    }
}
