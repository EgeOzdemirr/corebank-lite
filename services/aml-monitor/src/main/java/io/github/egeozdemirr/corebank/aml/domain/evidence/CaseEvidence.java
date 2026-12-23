package io.github.egeozdemirr.corebank.aml.domain.evidence;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the pack of a closed case has to prove (ADR-0034): every step up to the closure, the alerts with what triggered
 * them, the rule versions that raised them, and why the people who worked on it decided as they did. The last part is
 * confidential and kept apart.
 */
public record CaseEvidence(AmlCase closedCase, List<CaseStep> steps, List<TriagedAlert> alerts,
                           List<RegisteredRuleVersion> rules, ConfidentialEvidence confidential) {

    public CaseEvidence {
        Objects.requireNonNull(closedCase, "closedCase");
        steps = List.copyOf(steps);
        alerts = List.copyOf(alerts);
        rules = List.copyOf(rules);
        Objects.requireNonNull(confidential, "confidential");
        if (closedCase.status() != CaseStatus.CLOSED) {
            throw new IllegalArgumentException("evidence is kept of a closed case");
        }
        if (steps.size() != closedCase.version()) {
            throw new IllegalArgumentException("evidence has every step of the case");
        }
        Set<RuleReference> known = rules.stream().map(RegisteredRuleVersion::reference).collect(Collectors.toSet());
        if (alerts.isEmpty() || !alerts.stream().allMatch(alert -> known.contains(alert.alert().rule()))) {
            throw new IllegalArgumentException("evidence has the case's alerts, each with its rule version");
        }
        if (!confidential.hasNoteOf(proposalOf(steps))) {
            throw new IllegalArgumentException("evidence says why the case was closed");
        }
    }

    /** The second person's approval, which ended the case. */
    public StaffAction approval() {
        return closedCase.closed().orElseThrow();
    }

    public ClosureProposal conclusion() {
        return closedCase.proposal().orElseThrow();
    }

    public boolean hasReportDraft() {
        return conclusion().outcome() == ClosureOutcome.STR_DRAFTED;
    }

    /** The number of the step that proposed the closure as it was approved; its note is the reason for it. */
    private static int proposalOf(List<CaseStep> steps) {
        return steps.stream().filter(step -> step.action() == CaseAction.CLOSURE_PROPOSED)
                .mapToInt(CaseStep::number).max().orElseThrow();
    }
}
