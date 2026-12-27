package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.COLLEAGUE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOTE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOW;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.alertOn;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.heldBy;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.keptPartiesOf;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.sanctionsAlertOn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.NoteSubject;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyNameRefusal;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReturnReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReviewVerdict;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriageRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.casework.UndecidedAlertsException;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.domain.staff.InvalidNoteException;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.InMemoryCasework;
import io.github.egeozdemirr.corebank.aml.support.InMemoryEvidence;
import io.github.egeozdemirr.corebank.aml.support.RecordedViews;
import io.github.egeozdemirr.corebank.aml.support.TestCasework;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** Triage and cases through the use cases (ADR-0032), above all where a sanctions match's repeats go. */
class CaseworkServicesTest {

    private static final String ENTRY = "SDN-1001";
    private static final PageQuery FIRST_PAGE = new PageQuery(0, 10);
    private static final Viewer VIEWER = RecordedViews.investigating(SUPERVISOR);

    private final InMemoryCasework casework = new InMemoryCasework();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final CollectRepeatsService collection = new CollectRepeatsService(casework, casework, casework, casework,
            clock);
    private final List<PartyNameRefusal> refusals = new ArrayList<>();
    private final CheckNoteService noteCheck = ConfiguredNameMatching.noteCheck(casework, refusals::add);
    private final RecordCaseStepService steps = new RecordCaseStepService(casework, noteCheck, casework);
    private final WorkCaseService work = new WorkCaseService(new CaseAlerts(casework, casework), casework, steps,
            clock);
    private final InMemoryEvidence evidence = InMemoryEvidence.withKnownRules();
    private final KeepEvidenceService evidencePacks = new KeepEvidenceService(new GatherEvidenceService(casework,
            casework, evidence, casework, casework), evidence, evidence, evidence, evidence, evidence);
    private final DecideClosureService closures = new DecideClosureService(casework, casework, steps,
            evidencePacks, clock);
    private final DismissAlertService dismissals = new DismissAlertService(casework, casework, noteCheck, casework,
            casework, clock);
    private final ReviewDismissalService reviews = new ReviewDismissalService(casework, casework, casework, clock);
    private final ReadCaseworkService reads = new ReadCaseworkService(casework, casework, casework,
            new RecordedViews().recordedAt(clock));
    private final AccountId account = account();

    @Test
    void aDismissal_keepsItsNote_isAnnounced_andLeavesTheQueue() {
        AlertId alert = casework.store(alertOn(account));

        Dismissal dismissal = dismissals.dismiss(alert, DismissalReason.EXPECTED_ACTIVITY, NOTE, ANALYST);

        assertThat(dismissal.dismissed()).isEqualTo(new StaffAction(ANALYST, NOW));
        assertThat(casework.notes()).containsExactly(NOTE);
        assertThat(casework.decisions()).containsExactly(dismissal);
        assertThat(reads.alertsWithStatus(AlertStatus.NEW, FIRST_PAGE, VIEWER).items()).isEmpty();
        assertThat(reads.dismissalsAwaitingReview(FIRST_PAGE, VIEWER).totalItems()).as("not sampled").isZero();
        assertThatThrownBy(() -> work.open(alert, ANALYST)).isInstanceOf(TriageRefusedException.class);
    }

    @Test
    void anOverturnedDismissal_goesBackToTheQueue_andIntoACase() {
        AlertId alert = casework.store(alertOn(account));
        casework.sampleNext(true);
        dismissals.dismiss(alert, DismissalReason.EXPECTED_ACTIVITY, NOTE, ANALYST);
        assertThat(reads.dismissalsAwaitingReview(FIRST_PAGE, VIEWER).items()).extracting(TriagedAlert::id)
                .containsExactly(alert);

        reviews.review(alert, ReviewVerdict.OVERTURNED, SUPERVISOR);

        assertThat(reads.dismissalsAwaitingReview(FIRST_PAGE, VIEWER).items()).isEmpty();
        assertThat(casework.statusOf(alert)).isEqualTo(AlertStatus.NEW);
        assertThat(casework.decisions()).hasSize(2);
        work.open(alert, COLLEAGUE);
        assertThat(casework.statusOf(alert)).isEqualTo(AlertStatus.IN_CASE);
    }

    @Test
    void aCase_opensWithEveryRepeatOfItsSanctionsMatch_andNothingElse() {
        AlertId first = casework.store(sanctionsAlertOn(account, ENTRY));
        AlertId repeat = casework.store(sanctionsAlertOn(account, ENTRY));
        AlertId otherEntry = casework.store(sanctionsAlertOn(account, "SDN-1002"));
        AlertId otherAccount = casework.store(sanctionsAlertOn(account(), ENTRY));

        AmlCase opened = work.open(first, ANALYST);

        assertThat(reads.caseFile(opened.id(), VIEWER).steps()).singleElement().extracting(CaseStep::alerts)
                .asInstanceOf(
                InstanceOfAssertFactories.LIST).containsExactly(first, repeat);
        assertThat(casework.statusOf(otherEntry)).isEqualTo(AlertStatus.NEW);
        assertThat(casework.statusOf(otherAccount)).isEqualTo(AlertStatus.NEW);
    }

    @Test
    void aRepeatThatArrivesLater_joinsTheCase_byItself() {
        AmlCase opened = work.open(casework.store(sanctionsAlertOn(account, ENTRY)), ANALYST);

        AlertId repeat = arrives();

        assertThat(casework.statusOf(repeat)).isEqualTo(AlertStatus.IN_CASE);
        assertThat(casework.changes().getLast().step().actor()).isEqualTo(ActorId.CASE_COLLECTION);
        assertThat(casework.changes().getLast().after().version()).isEqualTo(opened.version() + 1);
    }

    /** Nobody asks for a pack and nobody can leave one out: the approval makes it, once, with the whole record. */
    @Test
    void anApprovedClosure_leavesAnEvidencePack_andNothingElseDoes() {
        AlertId alert = casework.store(sanctionsAlertOn(account, ENTRY));
        CaseId opened = work.open(alert, ANALYST).id();
        work.assign(opened, ANALYST);
        AmlCase pending = propose(opened);
        AmlCase returned = closures.sendBack(opened, pending.version(), ReturnReason.INSUFFICIENT_EVIDENCE, NOTE,
                SUPERVISOR);
        assertThat(evidence.announced()).isEmpty();
        assertThat(evidence.find(returned.id())).isEmpty();

        AmlCase closed = closures.approve(opened, propose(opened).version(), SUPERVISOR);

        EvidencePack pack = evidence.find(opened).orElseThrow();
        assertThat(evidence.announced()).containsExactly(pack);
        assertThat(pack.caseVersion()).isEqualTo(closed.version());
        assertThat(pack.approval()).isEqualTo(new StaffAction(SUPERVISOR, NOW));
        assertThat(new String(pack.content(), StandardCharsets.UTF_8)).contains(alert.toString(), "R05")
                .doesNotContain("R01").doesNotContain(TestCasework.TEXT);
    }

    /** Whoever a note is written about, its text outlives their data and is open to auditors (ADR-0034). */
    @Test
    void aNoteThatNamesAParty_isRefusedAtEveryStep_andNothingIsStored() {
        TriagedAlert alert = alertOn(account);
        TriagedAlert dismissible = alertOn(account);
        casework.store(alert);
        casework.store(dismissible);
        casework.keepParties(keptPartiesOf(alert));
        casework.holdBy(account, new PartyName("Zeynep Örnek"));
        CaseId opened = work.open(alert.id(), ANALYST).id();
        work.assign(opened, ANALYST);
        JustificationNote beneficiary = JustificationNote.of("The sale contract names ALICI Sentetik as the seller.");
        JustificationNote holder = JustificationNote.of("Örnek, Zeynep showed the sale contract of a flat.");

        for (JustificationNote named : List.of(beneficiary, holder)) {
            assertNamesParty(() -> work.recordNote(opened, named, ANALYST));
            assertNamesParty(() -> work.proposeClosure(opened, ClosureOutcome.FALSE_POSITIVE,
                    ClosureReason.DATA_ERROR, named, ANALYST));
        }
        assertNamesParty(() -> dismissals.dismiss(dismissible.id(), DismissalReason.DATA_ERROR, holder, ANALYST));
        AmlCase pending = work.proposeClosure(opened, ClosureOutcome.FALSE_POSITIVE, ClosureReason.DATA_ERROR, NOTE,
                ANALYST);
        assertNamesParty(() -> closures.sendBack(opened, pending.version(), ReturnReason.INSUFFICIENT_EVIDENCE,
                beneficiary, SUPERVISOR));

        assertThat(casework.notes()).containsExactly(NOTE);
        assertThat(casework.changes()).as("opened, assigned, proposed").hasSize(3);
        NoteSubject ofCase = new NoteSubject.OfCase(opened, account);
        assertThat(refusals).as("each refusal confirms a name, so each is on record").hasSize(6)
                .contains(new PartyNameRefusal(ofCase, ActorId.of(ANALYST), NOW), new PartyNameRefusal(ofCase,
                        ActorId.of(SUPERVISOR), NOW), new PartyNameRefusal(new NoteSubject.OfAlert(dismissible.id(),
                        account), ActorId.of(ANALYST), NOW));
        assertThat(casework.statusOf(dismissible.id())).isEqualTo(AlertStatus.NEW);
    }

    private static void assertNamesParty(ThrowingCallable writing) {
        assertThatThrownBy(writing).isInstanceOfSatisfying(InvalidNoteException.class,
                refused -> assertThat(refused).hasMessage("The note must not contain the name of a party of the alert"
                        + " or the case; write their part in it, such as the customer or the beneficiary")
                        .extracting(InvalidNoteException::errorCode).isEqualTo("NOTE_NAMES_PARTY"));
    }

    private AmlCase propose(CaseId id) {
        return work.proposeClosure(id, ClosureOutcome.FALSE_POSITIVE, ClosureReason.NOT_THE_LISTED_PARTY, NOTE,
                ANALYST);
    }

    /** Paid by a listed name every day: the closure is approved all the same, and the record shows every repeat. */
    @Test
    void whileAClosureWaits_repeatsJoinTheCase_andDoNotHoldUpItsApproval() {
        AmlCase pending = pendingSanctionsCase();
        List<AlertId> repeats = List.of(arrives(), arrives(), arrives());

        assertThat(repeats).allSatisfy(repeat ->
                assertThat(casework.statusOf(repeat)).isEqualTo(AlertStatus.IN_CASE));
        assertThat(reads.undecidedAlerts(pending.id(), FIRST_PAGE, VIEWER).items()).isEmpty();
        AmlCase closed = closures.approve(pending.id(), pending.version(), SUPERVISOR);

        assertThat(closed.status()).isEqualTo(CaseStatus.CLOSED);
        assertThat(reads.caseFile(pending.id(), VIEWER).steps())
                .filteredOn(step -> step.action() == CaseAction.REPEATS_COLLECTED)
                .flatExtracting(CaseStep::alerts).containsExactlyElementsOf(repeats);
    }

    /** Another rule, another entry and another account of the customer say something the case has not examined. */
    @Test
    void whileAClosureWaits_anyOtherAlertOfTheCustomer_holdsUpItsApproval() {
        CustomerId customer = new CustomerId(UUID.randomUUID());
        AccountId second = account();
        AmlCase pending = pendingCaseOn(heldBy(customer, sanctionsAlertOn(account, ENTRY)));
        List<TriagedAlert> others = List.of(alertOn(account), sanctionsAlertOn(account, "SDN-1002"),
                sanctionsAlertOn(second, ENTRY));

        List<AlertId> waiting = others.stream().map(other -> arrives(heldBy(customer, other))).toList();

        assertThat(waiting).allSatisfy(alert -> assertThat(casework.statusOf(alert)).isEqualTo(AlertStatus.NEW));
        assertThatThrownBy(() -> closures.approve(pending.id(), pending.version(), SUPERVISOR))
                .isInstanceOfSatisfying(UndecidedAlertsException.class, refused -> assertThat(refused.details())
                        .containsEntry("undecidedAlertCount", (long) waiting.size()));
    }

    @Test
    void aRepeatAfterTheClosure_isNew_andOpensACaseOfItsOwn() {
        AmlCase pending = pendingSanctionsCase();
        closures.approve(pending.id(), pending.version(), SUPERVISOR);
        AlertId later = arrives();

        assertThat(casework.statusOf(later)).isEqualTo(AlertStatus.NEW);
        AmlCase next = work.open(later, COLLEAGUE);

        assertThat(next.id()).isNotEqualTo(pending.id());
        assertThat(reads.casesWithStatus(CaseStatus.CLOSED, FIRST_PAGE, VIEWER).totalItems()).isOne();
    }

    @Test
    void anAlertWithoutAWaitingRepeat_changesNothing() {
        AmlCase pending = pendingSanctionsCase();
        int changesBefore = casework.changes().size();

        closures.sendBack(pending.id(), pending.version(), ReturnReason.WRONG_OUTCOME, NOTE, SUPERVISOR);
        collection.collect(new MatchGroupingKey(account(), SanctionsSource.OFAC_SDN, new ListEntryId(ENTRY)));

        assertThat(casework.changes()).hasSize(changesBefore + 1);
    }

    /** Structuring split across accounts comes together here: no single account shows it. */
    @Test
    void aCase_examinesAllAccountsOfItsCustomer_andClosesOnlyWhenNoneHasAnUndecidedAlert() {
        CustomerId customer = new CustomerId(UUID.randomUUID());
        AlertId first = casework.store(heldBy(customer, alertOn(account)));
        AlertId second = casework.store(heldBy(customer, alertOn(account())));
        AlertId third = casework.store(heldBy(customer, alertOn(account())));
        casework.store(heldBy(new CustomerId(UUID.randomUUID()), alertOn(account())));
        AmlCase opened = work.open(first, ANALYST);
        work.includeAlert(opened.id(), second, ANALYST);
        work.assign(opened.id(), ANALYST);
        AmlCase pending = work.proposeClosure(opened.id(), ClosureOutcome.TRUE_POSITIVE_NO_REPORT,
                ClosureReason.PURPOSE_DOCUMENTED, NOTE, ANALYST);

        assertThat(reads.undecidedAlerts(opened.id(), FIRST_PAGE, VIEWER).items()).extracting(TriagedAlert::id)
                .containsExactly(third);
        assertThatThrownBy(() -> closures.approve(opened.id(), pending.version(), SUPERVISOR))
                .isInstanceOf(UndecidedAlertsException.class);
        dismissals.dismiss(third, DismissalReason.EXPECTED_ACTIVITY, NOTE, COLLEAGUE);

        assertThat(closures.approve(opened.id(), pending.version(), SUPERVISOR).customer()).contains(customer);
    }

    @Test
    void aCaseOfAnUnknownCustomer_collectsAlertsOnItsAccountOnly() {
        AmlCase opened = work.open(casework.store(alertOn(account)), ANALYST);
        AlertId sameAccount = casework.store(alertOn(account));
        AlertId otherAccount = casework.store(alertOn(account()));

        work.includeAlert(opened.id(), sameAccount, COLLEAGUE);

        assertThat(casework.statusOf(sameAccount)).isEqualTo(AlertStatus.IN_CASE);
        assertRefused(() -> work.includeAlert(opened.id(), otherAccount, ANALYST), "ALERT_OF_OTHER_CUSTOMER");
        assertThat(casework.statusOf(otherAccount)).isEqualTo(AlertStatus.NEW);
    }

    @Test
    void notes_areKeptWithTheirSteps_andEveryStepIsAnnounced() {
        AmlCase opened = work.open(casework.store(alertOn(account)), ANALYST);
        work.recordNote(opened.id(), NOTE, ANALYST);
        work.assign(opened.id(), ANALYST);
        AmlCase pending = work.proposeClosure(opened.id(), ClosureOutcome.TRUE_POSITIVE_NO_REPORT,
                ClosureReason.PURPOSE_DOCUMENTED, NOTE, ANALYST);
        closures.approve(opened.id(), pending.version(), SUPERVISOR);

        assertThat(casework.notes()).hasSize(2);
        assertThat(casework.changes()).extracting(change -> change.step().action()).containsExactly(
                CaseAction.OPENED, CaseAction.NOTE_ADDED, CaseAction.ASSIGNED, CaseAction.CLOSURE_PROPOSED,
                CaseAction.CLOSED);
        assertThat(reads.caseFile(opened.id(), VIEWER).steps()).hasSize(5);
    }

    @Test
    void whatDoesNotExist_isNotFound() {
        AlertId noAlert = new AlertId(UUID.randomUUID());
        CaseId noCase = new CaseId(UUID.randomUUID());
        AlertId undecided = casework.store(alertOn(account));

        assertThatThrownBy(() -> reads.alert(noAlert, VIEWER).alert()).isInstanceOf(TriageRefusedException.class);
        assertThatThrownBy(() -> dismissals.dismiss(noAlert, DismissalReason.DATA_ERROR, NOTE, ANALYST))
                .isInstanceOf(TriageRefusedException.class);
        assertThatThrownBy(() -> reviews.review(noAlert, ReviewVerdict.UPHELD, SUPERVISOR))
                .isInstanceOf(TriageRefusedException.class);
        assertThatThrownBy(() -> reviews.review(undecided, ReviewVerdict.UPHELD, SUPERVISOR))
                .hasMessageContaining("has not been dismissed");
        assertThatThrownBy(() -> work.open(noAlert, ANALYST)).isInstanceOf(TriageRefusedException.class);
        assertRefused(() -> reads.caseFile(noCase, VIEWER), "CASE_NOT_FOUND");
        assertRefused(() -> reads.undecidedAlerts(noCase, FIRST_PAGE, VIEWER), "CASE_NOT_FOUND");
        assertRefused(() -> work.assign(noCase, ANALYST), "CASE_NOT_FOUND");
        assertRefused(() -> closures.approve(noCase, 1, SUPERVISOR), "CASE_NOT_FOUND");
    }

    private AmlCase pendingSanctionsCase() {
        return pendingCaseOn(sanctionsAlertOn(account, ENTRY));
    }

    private AmlCase pendingCaseOn(TriagedAlert alert) {
        AmlCase opened = work.open(casework.store(alert), ANALYST);
        work.assign(opened.id(), ANALYST);
        return work.proposeClosure(opened.id(), ClosureOutcome.FALSE_POSITIVE, ClosureReason.NOT_THE_LISTED_PARTY,
                NOTE, ANALYST);
    }

    /** Another alert on the account and entry, as the alert store takes it in. */
    private AlertId arrives() {
        return arrives(sanctionsAlertOn(account, ENTRY));
    }

    private AlertId arrives(TriagedAlert alert) {
        casework.store(alert);
        alert.groupingKey().ifPresent(collection::collect);
        return alert.id();
    }

    private static void assertRefused(ThrowingCallable step, String errorCode) {
        assertThatThrownBy(step).isInstanceOfSatisfying(CaseRefusedException.class,
                refused -> assertThat(refused.errorCode()).isEqualTo(errorCode));
    }
}
