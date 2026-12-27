package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.application.ViewedItems.Resource;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriageRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Alerts and cases for AML staff: ids, codes, amounts and times, and the parties as they mask themselves; never a note
 * (ADR-0030, ADR-0032). Everything shown is recorded with its reason, in the transaction that reads it (ADR-0038).
 */
@Service
public class ReadCaseworkService {

    private final TriagedAlerts alerts;
    private final Cases cases;
    private final AlertedPartyReader parties;
    private final RecordViewService views;

    public ReadCaseworkService(TriagedAlerts alerts, Cases cases, AlertedPartyReader parties,
                               RecordViewService views) {
        this.alerts = alerts;
        this.cases = cases;
        this.parties = parties;
        this.views = views;
    }

    /** The reason comes first: whoever gives none does not learn whether the alert exists. */
    @Transactional
    public AlertFile alert(AlertId id, Viewer viewer) {
        Optional<TriagedAlert> stored = alerts.find(id);
        ViewReason reason = viewer.reasonToSee(stored.flatMap(TriagedAlert::inCase).flatMap(cases::find));
        TriagedAlert found = stored.orElseThrow(() -> TriageRefusedException.noAlert(id));
        AlertFile file = new AlertFile(found, parties.ofAlert(id));
        views.shown(viewer, reason, ViewedItems.of(found));
        return file;
    }

    @Transactional
    public Page<TriagedAlert> alertsWithStatus(AlertStatus status, PageQuery page, Viewer viewer) {
        ViewReason reason = viewer.statedReason();
        Page<TriagedAlert> found = alerts.withStatus(status, page);
        views.shown(viewer, reason, ViewedItems.ofAlerts(Resource.ALERT_LIST, found.items()));
        return found;
    }

    @Transactional
    public Page<TriagedAlert> dismissalsAwaitingReview(PageQuery page, Viewer viewer) {
        ViewReason reason = viewer.statedReason();
        Page<TriagedAlert> found = alerts.awaitingReview(page);
        views.shown(viewer, reason, ViewedItems.ofAlerts(Resource.DISMISSAL_REVIEW_LIST, found.items()));
        return found;
    }

    @Transactional
    public CaseFile caseFile(CaseId id, Viewer viewer) {
        Optional<AmlCase> stored = cases.find(id);
        ViewReason reason = viewer.reasonToSee(stored);
        CaseFile file = new CaseFile(stored.orElseThrow(() -> CaseRefusedException.noCase(id)), cases.stepsOf(id));
        views.shown(viewer, reason, ViewedItems.ofCaseFile(file.amlCase(), file.steps()));
        return file;
    }

    /** What keeps the case's closure from being approved: undecided alerts on its customer's accounts. */
    @Transactional
    public Page<TriagedAlert> undecidedAlerts(CaseId id, PageQuery page, Viewer viewer) {
        Optional<AmlCase> stored = cases.find(id);
        ViewReason reason = viewer.reasonToSee(stored);
        AmlCase found = stored.orElseThrow(() -> CaseRefusedException.noCase(id));
        Page<TriagedAlert> undecided = alerts.undecidedOfHolderOf(found.account(), page);
        views.shown(viewer, reason, ViewedItems.ofUndecided(found, undecided.items()));
        return undecided;
    }

    @Transactional
    public Page<AmlCase> casesWithStatus(CaseStatus status, PageQuery page, Viewer viewer) {
        ViewReason reason = viewer.statedReason();
        Page<AmlCase> found = cases.withStatus(status, page);
        views.shown(viewer, reason, ViewedItems.ofCases(found.items()));
        return found;
    }

    /** An alert with who its transfers were between; callers show the parties masked. */
    public record AlertFile(TriagedAlert alert, List<AlertedParties> parties) {

        public AlertFile {
            Objects.requireNonNull(alert, "alert");
            parties = List.copyOf(parties);
        }
    }

    /** A case with its whole record. */
    public record CaseFile(AmlCase amlCase, List<CaseStep> steps) {

        public CaseFile {
            steps = List.copyOf(steps);
        }
    }
}
