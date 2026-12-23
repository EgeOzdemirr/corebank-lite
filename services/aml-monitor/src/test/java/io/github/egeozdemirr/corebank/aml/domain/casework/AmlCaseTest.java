package io.github.egeozdemirr.corebank.aml.domain.casework;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.COLLEAGUE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOW;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.by;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** A case's way from an alert to its closure, and who may take which step (ADR-0032). */
class AmlCaseTest {

    private static final AlertId ALERT = new AlertId(UUID.randomUUID());
    private static final ClosureProposal FALSE_POSITIVE = new ClosureProposal(ClosureOutcome.FALSE_POSITIVE,
            ClosureReason.EXPECTED_ACTIVITY, by(ANALYST));

    private static final CustomerId CUSTOMER = new CustomerId(UUID.randomUUID());

    private final AmlCase opened = AmlCase.open(new CaseId(UUID.randomUUID()), account(),
            Optional.of(CUSTOMER), List.of(ALERT), by(ANALYST))
            .after();
    private final AmlCase underReview = opened.assignTo(by(ANALYST)).after();
    private final AmlCase pending = underReview.proposeClosure(FALSE_POSITIVE).after();

    @Test
    void theWholeWay_countsItsSteps_andEndsWithAnotherPersonsApproval() {
        CaseChange closed = pending.approveClosure(pending.version(), UndecidedAlerts.NONE, by(SUPERVISOR));

        assertThat(List.of(opened.version(), underReview.version(), pending.version(), closed.after().version()))
                .containsExactly(1, 2, 3, 4);
        assertThat(List.of(opened.status(), underReview.status(), pending.status(), closed.after().status()))
                .containsExactly(CaseStatus.OPEN, CaseStatus.UNDER_REVIEW, CaseStatus.PENDING_CLOSURE,
                        CaseStatus.CLOSED);
        assertThat(closed.after().closed()).contains(by(SUPERVISOR));
        assertThat(closed.after().proposal()).contains(FALSE_POSITIVE);
        assertThat(closed.step().reason()).contains(ClosureReason.EXPECTED_ACTIVITY);
        assertThat(closed.after().analysts()).containsExactly(ANALYST);
    }

    @Test
    void aReturnedCase_keepsItsAnalyst_andNeedsANewProposal() {
        CaseChange returned = pending.returnToReview(pending.version(), ReturnReason.INSUFFICIENT_EVIDENCE,
                by(SUPERVISOR));

        assertThat(returned.after().status()).isEqualTo(CaseStatus.UNDER_REVIEW);
        assertThat(returned.after().assignee()).contains(ANALYST);
        assertThat(returned.after().proposal()).isEmpty();
        assertThat(returned.step().reason()).contains(ReturnReason.INSUFFICIENT_EVIDENCE);
        AmlCase again = returned.after().proposeClosure(FALSE_POSITIVE).after();
        assertThat(again.approveClosure(again.version(), UndecidedAlerts.NONE, by(SUPERVISOR)).after().status())
                .as("who sent a case back may approve it later").isEqualTo(CaseStatus.CLOSED);
    }

    /** Someone with both roles must not approve what they had a part in, even after handing the case over. */
    @Test
    void nobodyWhoWorkedOnTheCase_decidesOnIt() {
        AmlCase withNote = opened.addNote(by(SUPERVISOR)).after();
        AmlCase handedOver = withNote.assignTo(by(ANALYST)).after().assignTo(by(COLLEAGUE)).after()
                .proposeClosure(new ClosureProposal(ClosureOutcome.STR_DRAFTED, ClosureReason.UNEXPLAINED_ACTIVITY,
                        by(COLLEAGUE))).after();

        for (StaffId worked : List.of(ANALYST, COLLEAGUE, SUPERVISOR)) {
            assertRefused(() -> handedOver.approveClosure(handedOver.version(), UndecidedAlerts.NONE, by(worked)),
                    "CASE_SELF_APPROVAL");
            assertRefused(() -> handedOver.returnToReview(handedOver.version(), ReturnReason.WRONG_OUTCOME, by(worked)),
                    "CASE_SELF_APPROVAL");
        }
    }

    @Test
    void onlyTheAssignedAnalyst_proposes_andOnlyUnderReview() {
        ClosureProposal colleagues = new ClosureProposal(ClosureOutcome.FALSE_POSITIVE, ClosureReason.DATA_ERROR,
                by(COLLEAGUE));

        assertRefused(() -> underReview.proposeClosure(colleagues), "CASE_NOT_ASSIGNED_TO_YOU");
        assertRefused(() -> opened.proposeClosure(FALSE_POSITIVE), "CASE_NOT_UNDER_REVIEW");
        assertRefused(() -> underReview.assignTo(by(ANALYST)), "CASE_ALREADY_ASSIGNED");
        assertThat(underReview.assignTo(by(COLLEAGUE)).after().proposeClosure(colleagues).after().status())
                .isEqualTo(CaseStatus.PENDING_CLOSURE);
    }

    @Test
    void whileAClosureWaits_andOnceClosed_peopleAddNothing() {
        AmlCase closed = pending.approveClosure(pending.version(), UndecidedAlerts.NONE, by(SUPERVISOR)).after();

        for (AmlCase frozen : List.of(pending, closed)) {
            assertRefused(() -> frozen.addAlerts(opened.account(), opened.customer(), List.of(ALERT), by(ANALYST)),
                    "CASE_NOT_WORKED_ON");
            assertRefused(() -> frozen.addNote(by(ANALYST)), "CASE_NOT_WORKED_ON");
            assertRefused(() -> frozen.assignTo(by(COLLEAGUE)), "CASE_NOT_WORKED_ON");
        }
        assertRefused(() -> closed.collectRepeats(List.of(ALERT), NOW), "CASE_NOT_WORKED_ON");
        assertRefused(() -> closed.approveClosure(closed.version(), UndecidedAlerts.NONE, by(SUPERVISOR)),
                "NO_CLOSURE_PROPOSED");
        assertRefused(() -> underReview.approveClosure(underReview.version(), UndecidedAlerts.NONE, by(SUPERVISOR)),
                "NO_CLOSURE_PROPOSED");
    }

    @Test
    void aDecision_isAboutTheVersionTheSupervisorSaw() {
        assertRefused(() -> pending.approveClosure(pending.version() - 1, UndecidedAlerts.NONE, by(SUPERVISOR)),
                "CASE_CHANGED");
        assertRefused(() -> pending.returnToReview(pending.version() - 1, ReturnReason.WRONG_OUTCOME,
                by(SUPERVISOR)), "CASE_CHANGED");
    }

    /** Somebody paid every day by a listed name would otherwise never have a case closed. */
    @Test
    void aRepeatWhileAClosureWaits_joins_andTheSupervisorsDecisionStillStands() {
        AmlCase joined = pending.collectRepeats(List.of(ALERT), NOW).after()
                .collectRepeats(List.of(new AlertId(UUID.randomUUID())), NOW).after();

        assertThat(joined.status()).isEqualTo(CaseStatus.PENDING_CLOSURE);
        assertThat(joined.proposal()).contains(FALSE_POSITIVE);
        assertThat(joined.version()).isEqualTo(pending.version() + 2);
        for (int seen = pending.version(); seen <= joined.version(); seen++) {
            assertThat(joined.approveClosure(seen, UndecidedAlerts.NONE, by(SUPERVISOR)).after().version())
                    .isEqualTo(joined.version() + 1);
        }
        assertThat(joined.returnToReview(pending.version(), ReturnReason.WRONG_OUTCOME, by(SUPERVISOR)).after()
                .status()).isEqualTo(CaseStatus.UNDER_REVIEW);
        assertRefused(() -> joined.approveClosure(pending.version() - 1, UndecidedAlerts.NONE, by(SUPERVISOR)),
                "CASE_CHANGED");
        assertRefused(() -> joined.approveClosure(joined.version() + 1, UndecidedAlerts.NONE, by(SUPERVISOR)),
                "CASE_CHANGED");
    }

    /** Repeats never carry an approval over to another proposal. */
    @Test
    void aNewProposalAfterRepeats_isAnotherDecision() {
        AmlCase joined = pending.collectRepeats(List.of(ALERT), NOW).after();
        AmlCase again = joined.returnToReview(joined.version(), ReturnReason.WRONG_OUTCOME, by(SUPERVISOR)).after()
                .proposeClosure(FALSE_POSITIVE).after();

        assertRefused(() -> again.approveClosure(joined.version(), UndecidedAlerts.NONE, by(SUPERVISOR)),
                "CASE_CHANGED");
    }

    @Test
    void collectedRepeats_areTheSystemsStep_andMakeNobodyAnAnalystOfTheCase() {
        CaseChange collected = underReview.collectRepeats(List.of(ALERT), NOW);

        assertThat(collected.step().actor()).isEqualTo(ActorId.CASE_COLLECTION);
        assertThat(collected.after().analysts()).isEqualTo(underReview.analysts());
        assertThat(collected.after().version()).isEqualTo(underReview.version() + 1);
        assertThat(underReview.addAlerts(opened.account(), opened.customer(), List.of(ALERT),
                by(COLLEAGUE)).after().analysts())
                .containsExactlyInAnyOrder(ANALYST, COLLEAGUE);
    }

    @ParameterizedTest
    @EnumSource(ClosureReason.class)
    void aReason_belongsToOneOutcome(ClosureReason reason) {
        for (ClosureOutcome outcome : ClosureOutcome.values()) {
            if (outcome == reason.outcome()) {
                assertThat(new ClosureProposal(outcome, reason, by(ANALYST)).reason()).isEqualTo(reason);
            } else {
                assertRefused(() -> new ClosureProposal(outcome, reason, by(ANALYST)), "REASON_OF_ANOTHER_OUTCOME");
            }
        }
    }

    @Test
    void aCaseThatContradictsItself_isNotBuilt() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AmlCase(opened.id(), opened.account(),
                opened.customer(), CaseStatus.CLOSED, 2, 2, opened.opened(), Set.of(ANALYST), Optional.of(ANALYST),
                Optional.empty(), Optional.empty()));
        for (int noStepOfTheCase : new int[] {0, 2}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new AmlCase(opened.id(), opened.account(),
                    opened.customer(), CaseStatus.OPEN, 1, noStepOfTheCase, opened.opened(), Set.of(ANALYST),
                    Optional.empty(), Optional.empty(), Optional.empty()));
        }
        assertThatIllegalArgumentException().isThrownBy(() -> new CaseChange(underReview,
                opened.addNote(by(ANALYST)).after().addNote(by(ANALYST)).step()));
        assertThatIllegalArgumentException().isThrownBy(() -> new CaseStep(new CaseStepId(UUID.randomUUID()), 0,
                CaseAction.OPENED, ActorId.of(ANALYST), NOW, List.of(), Optional.empty()));
    }

    /** AML looks at a person: which of their accounts an alert is on makes no difference. */
    @Test
    void alertsOnAnyAccountOfTheCustomer_joinTheCase_andNobodyElses() {
        List<AlertId> found = List.of(new AlertId(UUID.randomUUID()));

        assertThat(opened.addAlerts(account(), Optional.of(CUSTOMER), found, by(ANALYST)).step().alerts())
                .isEqualTo(found);
        assertRefused(() -> opened.addAlerts(account(), Optional.of(new CustomerId(UUID.randomUUID())), found,
                by(ANALYST)), "ALERT_OF_OTHER_CUSTOMER");
        assertRefused(() -> opened.addAlerts(account(), Optional.empty(), found, by(ANALYST)),
                "ALERT_OF_OTHER_CUSTOMER");
    }

    /** Two unknown customers are not the same one. */
    @Test
    void whileTheCustomerIsNotKnown_aCaseTakesAlertsOnItsAccountOnly() {
        AmlCase unknown = AmlCase.open(new CaseId(UUID.randomUUID()), account(), Optional.empty(), List.of(ALERT),
                by(ANALYST)).after();
        List<AlertId> found = List.of(new AlertId(UUID.randomUUID()));

        assertThat(unknown.addAlerts(unknown.account(), Optional.empty(), found, by(ANALYST)).step().alerts())
                .isEqualTo(found);
        assertRefused(() -> unknown.addAlerts(account(), Optional.empty(), found, by(ANALYST)),
                "ALERT_OF_OTHER_CUSTOMER");
    }

    @Test
    void aClosure_isNotApprovedOverUndecidedAlerts_andTheRefusalListsThem() {
        AmlCase pending = opened.assignTo(by(ANALYST)).after().proposeClosure(new ClosureProposal(
                ClosureOutcome.FALSE_POSITIVE, ClosureReason.DATA_ERROR, by(ANALYST))).after();
        AlertId waiting = new AlertId(UUID.randomUUID());

        assertThatThrownBy(() -> pending.approveClosure(pending.version(),
                new UndecidedAlerts(List.of(waiting), 1), by(SUPERVISOR)))
                .isInstanceOfSatisfying(UndecidedAlertsException.class, refused -> assertThat(refused.details())
                        .containsEntry("undecidedAlertIds", List.of(waiting.value()))
                        .containsEntry("undecidedAlertCount", 1L));
        assertThat(pending.approveClosure(pending.version(), UndecidedAlerts.NONE, by(SUPERVISOR)).after().status())
                .isEqualTo(CaseStatus.CLOSED);
        assertThatIllegalArgumentException().isThrownBy(() -> new UndecidedAlerts(List.of(waiting), 0));
    }

    private static void assertRefused(ThrowingCallable step, String errorCode) {
        assertThatThrownBy(step).isInstanceOfSatisfying(CaseRefusedException.class,
                refused -> assertThat(refused.errorCode()).isEqualTo(errorCode));
    }
}
