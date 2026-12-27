package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft.ReportedAlert;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Puts the draft of a suspicious transaction report together from its case (ADR-0032). */
@Service
public class DraftReportService {

    private final Cases cases;
    private final TriagedAlerts alerts;
    private final AlertedPartyReader parties;
    private final RecordViewService views;

    public DraftReportService(Cases cases, TriagedAlerts alerts, AlertedPartyReader parties,
                              RecordViewService views) {
        this.cases = cases;
        this.alerts = alerts;
        this.parties = parties;
        this.views = views;
    }

    /** Recorded as a look at the case (ADR-0038). */
    @Transactional
    public ReportDraft draft(CaseId id, Viewer viewer) {
        Optional<AmlCase> stored = cases.find(id);
        ViewReason reason = viewer.reasonToSee(stored);
        AmlCase reported = stored.orElseThrow(() -> CaseRefusedException.noCase(id));
        ReportDraft draft = new ReportDraft(reported, alerts.examinedIn(id).stream()
                .map(alert -> new ReportedAlert(alert, parties.ofAlert(alert.id()))).toList());
        views.shown(viewer, reason, ViewedItems.of(draft));
        return draft;
    }
}
