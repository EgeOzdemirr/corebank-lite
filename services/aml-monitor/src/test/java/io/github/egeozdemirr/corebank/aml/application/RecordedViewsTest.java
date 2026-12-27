package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.COLLEAGUE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOW;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.alertOn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.application.ViewedItems.Resource;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.UndecidedAlerts;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReasonException;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import io.github.egeozdemirr.corebank.aml.support.InMemoryCasework;
import io.github.egeozdemirr.corebank.aml.support.RecordedViews;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What is recorded about a look at alerts and cases, and with which reason (ADR-0038). */
class RecordedViewsTest {

    private static final PageQuery FIRST_PAGE = new PageQuery(0, 10);

    private final InMemoryCasework casework = new InMemoryCasework();
    private final RecordedViews views = new RecordedViews();
    private final ReadCaseworkService reads = new ReadCaseworkService(casework, casework, casework,
            views.recordedAt(Clock.fixed(NOW, ZoneOffset.UTC)));
    private final AccountId account = account();
    private final AlertId alert = casework.store(alertOn(account));
    private final AmlCase inHand = caseOfTheAnalyst();

    @Test
    void aLookAtACase_namesItItsAlertsAndItsAccount() {
        reads.caseFile(inHand.id(), RecordedViews.investigating(SUPERVISOR));

        assertThat(views.all()).containsExactly(new AmlView(new ViewedItems(Resource.CASE, List.of(alert),
                List.of(inHand.id()), List.of(account), List.of(), List.of()), ViewReason.INVESTIGATION,
                new StaffAction(SUPERVISOR, NOW)));
    }

    /** What the analyst says does not count while the case is in their hands: the record says what is so. */
    @Test
    void theAssignment_isTheReason_whateverTheAnalystSays() {
        reads.caseFile(inHand.id(), RecordedViews.investigating(ANALYST));
        reads.alert(alert, sayingNothing(ANALYST));
        reads.undecidedAlerts(inHand.id(), FIRST_PAGE, sayingNothing(ANALYST));

        assertThat(views.all()).extracting(AmlView::reason).containsOnly(ViewReason.ASSIGNED_CASE);
        assertThat(views.all()).extracting(view -> view.items().resource())
                .containsExactly(Resource.CASE, Resource.ALERT, Resource.UNDECIDED_ALERT_LIST);
    }

    /** The assignment stays in the record of a closed case, and is no work any more. */
    @Test
    void aClosedCase_isInNobodysHands() {
        StaffAction proposed = new StaffAction(ANALYST, NOW);
        AmlCase closed = inHand.proposeClosure(new ClosureProposal(ClosureOutcome.FALSE_POSITIVE,
                ClosureReason.EXPECTED_ACTIVITY, proposed)).after();
        assertThat(closed.isInHandsOf(ANALYST)).as("while the closure waits").isTrue();

        closed = closed.approveClosure(closed.version(), new UndecidedAlerts(List.of(), 0),
                new StaffAction(SUPERVISOR, NOW)).after();

        assertThat(inHand.isInHandsOf(COLLEAGUE)).isFalse();
        assertThat(closed.assignee()).contains(ANALYST);
        assertThat(closed.isInHandsOf(ANALYST)).isFalse();
    }

    @Test
    void aLookWithoutAReason_isNeitherAnsweredNorRecorded() {
        assertThatThrownBy(() -> reads.caseFile(inHand.id(), sayingNothing(COLLEAGUE)))
                .isInstanceOf(ViewReasonException.class);
        assertThatThrownBy(() -> reads.alertsWithStatus(AlertStatus.NEW, FIRST_PAGE, sayingNothing(ANALYST)))
                .as("a list is about other people's cases too").isInstanceOf(ViewReasonException.class);

        assertThat(views.all()).isEmpty();
    }

    /** Somebody who looked at an empty queue looked at it. */
    @Test
    void anEmptyPage_isARecordToo() {
        reads.casesWithStatus(CaseStatus.PENDING_CLOSURE, FIRST_PAGE, RecordedViews.investigating(SUPERVISOR));

        assertThat(views.all()).singleElement().extracting(view -> view.items().cases()).isEqualTo(List.of());
    }

    @Test
    void whatCannotBeRecorded_isNotShown() {
        views.failToRecord();

        assertThatThrownBy(() -> reads.caseFile(inHand.id(), sayingNothing(ANALYST)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reads.alert(alert, RecordedViews.investigating(SUPERVISOR)))
                .isInstanceOf(IllegalStateException.class);
    }

    private static Viewer sayingNothing(StaffId staff) {
        return new Viewer(staff, false, Optional.empty());
    }

    private AmlCase caseOfTheAnalyst() {
        CaseChange opened = AmlCase.open(new CaseId(UUID.randomUUID()), account, Optional.empty(), List.of(alert),
                new StaffAction(COLLEAGUE, NOW));
        CaseChange assigned = opened.after().assignTo(new StaffAction(ANALYST, NOW));
        casework.add(opened, Optional.empty());
        casework.add(assigned, Optional.empty());
        return assigned.after();
    }
}
