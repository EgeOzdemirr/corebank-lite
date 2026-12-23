package io.github.egeozdemirr.corebank.aml.domain.casework;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.alertOn;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.by;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A report draft exists only for a case that concluded one is needed (ADR-0032). */
class ReportDraftTest {

    private final TriagedAlert alert = alertOn(account());

    @Test
    void aCaseThatConcludedAReportIsNeeded_hasADraft_beforeAndAfterTheApproval() {
        AmlCase proposed = proposed(ClosureOutcome.STR_DRAFTED, ClosureReason.UNEXPLAINED_ACTIVITY);
        AmlCase closed = proposed.approveClosure(proposed.version(), UndecidedAlerts.NONE, by(SUPERVISOR)).after();

        assertThat(draft(proposed).conclusion().reason()).isEqualTo(ClosureReason.UNEXPLAINED_ACTIVITY);
        assertThat(draft(closed).activityFrom()).isEqualTo(alert.alert().window().from());
        assertThat(draft(closed).activityUntil()).isEqualTo(alert.alert().window().until());
    }

    @Test
    void anyOtherConclusion_orNone_hasNoDraft() {
        AmlCase falsePositive = proposed(ClosureOutcome.FALSE_POSITIVE, ClosureReason.DATA_ERROR);
        AmlCase opened = AmlCase.open(new CaseId(UUID.randomUUID()), alert.alert().accountId(), Optional.empty(),
                List.of(alert.id()), by(ANALYST)).after();

        assertThatThrownBy(() -> draft(falsePositive)).isInstanceOf(CaseRefusedException.class);
        assertThatThrownBy(() -> draft(opened)).isInstanceOf(CaseRefusedException.class);
    }

    private ReportDraft draft(AmlCase reported) {
        return new ReportDraft(reported, List.of(new ReportDraft.ReportedAlert(alert, List.of())));
    }

    private AmlCase proposed(ClosureOutcome outcome, ClosureReason reason) {
        AmlCase opened = AmlCase.open(new CaseId(UUID.randomUUID()), alert.alert().accountId(), Optional.empty(),
                List.of(alert.id()), by(ANALYST)).after();
        return opened.assignTo(by(ANALYST)).after()
                .proposeClosure(new ClosureProposal(outcome, reason, by(ANALYST))).after();
    }
}
