package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.DraftReportService;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Shows AML staff the draft of a suspicious transaction report (ADR-0032). Log lines name ids only. */
@RestController
public class ReportDraftController {

    private static final Logger LOG = LoggerFactory.getLogger(ReportDraftController.class);

    private final DraftReportService reports;

    public ReportDraftController(DraftReportService reports) {
        this.reports = reports;
    }

    @GetMapping(CaseController.PATH + "/{caseId}/report-draft")
    public ReportDraftResponse draft(@PathVariable UUID caseId, Principal reader) {
        ReportDraftResponse draft = ReportDraftResponse.from(reports.draft(new CaseId(caseId)));
        LOG.info("Report draft of case {} read by {}, parties masked", caseId, reader.getName());
        return draft;
    }
}
