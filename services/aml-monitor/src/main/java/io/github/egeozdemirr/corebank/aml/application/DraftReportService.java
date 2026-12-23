package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft.ReportedAlert;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Puts the draft of a suspicious transaction report together from its case (ADR-0032). */
@Service
public class DraftReportService {

    private final Cases cases;
    private final TriagedAlerts alerts;
    private final AlertedPartyReader parties;

    public DraftReportService(Cases cases, TriagedAlerts alerts, AlertedPartyReader parties) {
        this.cases = cases;
        this.alerts = alerts;
        this.parties = parties;
    }

    @Transactional(readOnly = true)
    public ReportDraft draft(CaseId id) {
        AmlCase reported = cases.find(id).orElseThrow(() -> CaseRefusedException.noCase(id));
        return new ReportDraft(reported, alerts.examinedIn(id).stream()
                .map(alert -> new ReportedAlert(alert, parties.ofAlert(alert.id()))).toList());
    }
}
