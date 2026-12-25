package io.github.egeozdemirr.corebank.itgc.domain.casework;

import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The step that closed a case, together with the steps before it that are on record. */
record CaseClosure(CaseStep closing, List<CaseStep> before) {

    static final String BY_PROPOSER = "APPROVER_IS_PROPOSER";
    static final String BY_ASSIGNEE = "APPROVER_IS_ASSIGNEE";
    static final String BY_WORKER = "APPROVER_WORKED_ON_CASE";
    static final String WITHOUT_APPROVER = "CLOSURE_WITHOUT_APPROVER";
    static final String WITHOUT_REASON = "CLOSURE_WITHOUT_REASON";
    static final String STEPS_NOT_SEEN = "CASE_STEPS_NOT_SEEN";
    private static final String NOBODY = "nobody";

    CaseClosure {
        before = List.copyOf(before);
    }

    Subject subject() {
        return new Subject(closing.eventId().toString(), "closure of case " + closing.caseId());
    }

    ExaminedItem asItem() {
        return new ExaminedItem(subject(), Map.of("caseId", closing.caseId().toString(),
                "closedBy", closing.roles().closedBy().orElse(NOBODY),
                "proposedBy", closing.roles().proposedBy().orElse(NOBODY),
                "assignedTo", closing.roles().assignedTo().orElse(NOBODY),
                "reasonCode", closing.reasonCode().orElse("none"),
                "stepsBefore", Integer.toString(before.size()),
                "closedAt", closing.happenedAt().toString()));
    }

    List<Finding> breaches() {
        List<Finding> breaches = new ArrayList<>();
        closing.roles().closedBy().ifPresentOrElse(approver -> breaches.addAll(partsOf(approver)),
                () -> breaches.add(finding(WITHOUT_APPROVER, closing.actor())));
        if (closing.reasonCode().filter(reason -> !reason.isBlank()).isEmpty()) {
            breaches.add(finding(WITHOUT_REASON, "closed without a reason code"));
        }
        long seen = before.stream().map(CaseStep::number).distinct().count();
        long expected = closing.number() - 1L;
        if (seen < expected) {
            breaches.add(finding(STEPS_NOT_SEEN, (expected - seen) + " of " + expected + " earlier steps"));
        }
        return breaches;
    }

    /** What else the approver was in this case; one finding, the plainest, for each closure. */
    private List<Finding> partsOf(String approver) {
        Optional<String> approverAsWell = Optional.of(approver);
        if (approverAsWell.equals(closing.roles().proposedBy())) {
            return List.of(finding(BY_PROPOSER, approver));
        }
        if (approverAsWell.equals(closing.roles().assignedTo())) {
            return List.of(finding(BY_ASSIGNEE, approver));
        }
        boolean worked = before.stream().anyMatch(step -> step.action().isWork() && step.actor().equals(approver)
                || approverAsWell.equals(step.roles().assignedTo()));
        return worked ? List.of(finding(BY_WORKER, approver)) : List.of();
    }

    private Finding finding(String code, String matter) {
        return new Finding(code, subject(), matter);
    }
}
