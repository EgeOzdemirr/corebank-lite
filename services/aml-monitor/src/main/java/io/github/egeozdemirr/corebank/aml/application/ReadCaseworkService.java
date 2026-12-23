package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriageRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Alerts and cases for AML staff: ids, codes, amounts and times, never a note or a party (ADR-0030, ADR-0032). */
@Service
public class ReadCaseworkService {

    private final TriagedAlerts alerts;
    private final Cases cases;

    public ReadCaseworkService(TriagedAlerts alerts, Cases cases) {
        this.alerts = alerts;
        this.cases = cases;
    }

    @Transactional(readOnly = true)
    public TriagedAlert alert(AlertId id) {
        return alerts.find(id).orElseThrow(() -> TriageRefusedException.noAlert(id));
    }

    @Transactional(readOnly = true)
    public Page<TriagedAlert> alertsWithStatus(AlertStatus status, PageQuery page) {
        return alerts.withStatus(status, page);
    }

    @Transactional(readOnly = true)
    public Page<TriagedAlert> dismissalsAwaitingReview(PageQuery page) {
        return alerts.awaitingReview(page);
    }

    @Transactional(readOnly = true)
    public CaseFile caseFile(CaseId id) {
        return new CaseFile(cases.find(id).orElseThrow(() -> CaseRefusedException.noCase(id)), cases.stepsOf(id));
    }

    @Transactional(readOnly = true)
    public Page<AmlCase> casesWithStatus(CaseStatus status, PageQuery page) {
        return cases.withStatus(status, page);
    }

    /** A case with its whole record. */
    public record CaseFile(AmlCase amlCase, List<CaseStep> steps) {

        public CaseFile {
            steps = List.copyOf(steps);
        }
    }
}
