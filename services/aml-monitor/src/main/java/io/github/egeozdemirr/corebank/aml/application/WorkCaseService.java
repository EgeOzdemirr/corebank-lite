package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What analysts do with cases (ADR-0032): open one, take it on, add alerts and notes, and propose its closure. */
@Service
public class WorkCaseService {

    private final CaseAlerts caseAlerts;
    private final Cases cases;
    private final RecordCaseStepService steps;
    private final Clock clock;

    public WorkCaseService(CaseAlerts caseAlerts, Cases cases, RecordCaseStepService steps,
                           Clock clock) {
        this.caseAlerts = caseAlerts;
        this.cases = cases;
        this.steps = steps;
        this.clock = clock;
    }

    @Transactional
    public AmlCase open(AlertId alert, StaffId analyst) {
        CaseAlerts.Joining joining = caseAlerts.joining(alert);
        return steps.record(AmlCase.open(new CaseId(UUID.randomUUID()), joining.account(),
                joining.customer(), joining.alerts(), now(analyst)));
    }

    @Transactional
    public AmlCase includeAlert(CaseId id, AlertId alert, StaffId analyst) {
        CaseAlerts.Joining joining = caseAlerts.joining(alert);
        return steps.record(forChange(id).addAlerts(joining.account(), joining.customer(), joining.alerts(),
                now(analyst)));
    }

    /** The analyst takes the case on, or over from a colleague. */
    @Transactional
    public AmlCase assign(CaseId id, StaffId analyst) {
        return steps.record(forChange(id).assignTo(now(analyst)));
    }

    @Transactional
    public AmlCase recordNote(CaseId id, JustificationNote note, StaffId analyst) {
        return steps.record(forChange(id).addNote(now(analyst)), note);
    }

    @Transactional
    public AmlCase proposeClosure(CaseId id, ClosureOutcome outcome, ClosureReason reason, JustificationNote note,
                                  StaffId analyst) {
        ClosureProposal proposal = new ClosureProposal(outcome, reason, now(analyst));
        return steps.record(forChange(id).proposeClosure(proposal), note);
    }

    private AmlCase forChange(CaseId id) {
        return cases.findForChange(id).orElseThrow(() -> CaseRefusedException.noCase(id));
    }

    private StaffAction now(StaffId analyst) {
        return new StaffAction(analyst, clock.instant());
    }
}
