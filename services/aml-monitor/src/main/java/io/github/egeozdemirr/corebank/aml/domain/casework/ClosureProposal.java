package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.Objects;

/** The outcome the assigned analyst proposes, and why. */
public record ClosureProposal(ClosureOutcome outcome, ClosureReason reason, StaffAction proposed) {

    public ClosureProposal {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(proposed, "proposed");
        if (reason.outcome() != outcome) {
            throw CaseRefusedException.reasonOfAnotherOutcome(reason, outcome);
        }
    }
}
