package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReturnReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.casework.UndecidedAlerts;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A supervisor decides on a proposed closure (ADR-0032): approves it, or sends the case back with a reason and a note.
 * Both name the version the supervisor looked at, so nobody approves a proposal they have not seen.
 */
@Service
public class DecideClosureService {

    /** How many undecided alerts a refusal lists; it says how many there are in all. */
    private static final PageQuery LISTED = new PageQuery(0, 100);

    private final Cases cases;
    private final TriagedAlerts alerts;
    private final RecordCaseStepService steps;
    private final KeepEvidenceService evidence;
    private final Clock clock;

    public DecideClosureService(Cases cases, TriagedAlerts alerts, RecordCaseStepService steps,
                                KeepEvidenceService evidence, Clock clock) {
        this.cases = cases;
        this.alerts = alerts;
        this.steps = steps;
        this.evidence = evidence;
        this.clock = clock;
    }

    @Transactional
    public AmlCase approve(CaseId id, int reviewedVersion, StaffId supervisor) {
        AmlCase waiting = forChange(id);
        AmlCase closed = steps.record(waiting.approveClosure(reviewedVersion, undecided(waiting), now(supervisor)));
        evidence.keep(closed);
        return closed;
    }

    @Transactional
    public AmlCase sendBack(CaseId id, int reviewedVersion, ReturnReason reason, JustificationNote note,
                            StaffId supervisor) {
        return steps.record(forChange(id).returnToReview(reviewedVersion, reason, now(supervisor)), note);
    }

    private UndecidedAlerts undecided(AmlCase waiting) {
        Page<TriagedAlert> queued = alerts.undecidedOfHolderOf(waiting.account(), LISTED);
        return new UndecidedAlerts(queued.items().stream().map(TriagedAlert::id).toList(), queued.totalItems());
    }

    private AmlCase forChange(CaseId id) {
        return cases.findForChange(id).orElseThrow(() -> CaseRefusedException.noCase(id));
    }

    private StaffAction now(StaffId supervisor) {
        return new StaffAction(supervisor, clock.instant());
    }
}
