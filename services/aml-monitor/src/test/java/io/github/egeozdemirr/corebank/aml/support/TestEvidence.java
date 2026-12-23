package io.github.egeozdemirr.corebank.aml.support;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOW;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.by;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.casework.UndecidedAlerts;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.ConfidentialEvidence;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The evidence of a sanctions case with one repeat, from its opening to the supervisor's approval. */
public final class TestEvidence {

    private static final int PROPOSAL = 4;
    private static final TriagedAlert FIRST = TestCasework.sanctionsAlertOn(TestCasework.account(), "SDN-1001");
    private static final TriagedAlert REPEAT = TestCasework.sanctionsAlertOn(FIRST.alert().accountId(), "SDN-1001");
    private static final CaseId CASE = new CaseId(UUID.randomUUID());
    private static final CustomerId CUSTOMER = new CustomerId(UUID.randomUUID());

    /** The note of the closure's proposal, and the parties of the first alert's transfer; the repeat's never came. */
    private static final ConfidentialEvidence CONFIDENTIAL = new ConfidentialEvidence(
            List.of(new StepNote(PROPOSAL, TestCasework.NOTE)), List.of(TestCasework.keptPartiesOf(FIRST),
                    AlertedParties.without(REPEAT.alert().transfers().getFirst(), AlertPartyState.UNAVAILABLE)));

    private TestEvidence() {
    }

    public static CaseEvidence of(ClosureOutcome outcome, ClosureReason reason) {
        List<CaseStep> steps = new ArrayList<>();
        AmlCase pending = proposed(outcome, reason, steps);
        AmlCase closed = record(steps, pending.approveClosure(pending.version(), UndecidedAlerts.NONE,
                by(SUPERVISOR)));
        return new CaseEvidence(closed, steps, List.of(FIRST, REPEAT), TestCasework.registeredRules(), CONFIDENTIAL);
    }

    public static AmlCase pendingCase() {
        return proposed(ClosureOutcome.FALSE_POSITIVE, ClosureReason.NOT_THE_LISTED_PARTY, new ArrayList<>());
    }

    private static AmlCase proposed(ClosureOutcome outcome, ClosureReason reason, List<CaseStep> steps) {
        AmlCase opened = record(steps, AmlCase.open(CASE, FIRST.alert().accountId(), Optional.of(CUSTOMER),
                List.of(FIRST.id()), by(ANALYST)));
        AmlCase assigned = record(steps, opened.assignTo(by(ANALYST)));
        AmlCase joined = record(steps, assigned.collectRepeats(List.of(REPEAT.id()), NOW.plus(Duration.ofHours(1))));
        return record(steps, joined.proposeClosure(new ClosureProposal(outcome, reason, by(ANALYST))));
    }

    private static AmlCase record(List<CaseStep> steps, CaseChange change) {
        steps.add(change.step());
        return change.after();
    }
}
