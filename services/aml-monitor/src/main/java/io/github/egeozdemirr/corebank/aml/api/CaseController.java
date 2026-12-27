package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.ReadCaseworkService;
import io.github.egeozdemirr.corebank.aml.application.WorkCaseService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Cases for AML staff (ADR-0032): analysts open and work them. {@link CaseClosureController} is the supervisors'. */
@RestController
@RequestMapping(CaseController.PATH)
public class CaseController {

    static final String PATH = "/api/v1/aml/cases";

    private static final Logger LOG = LoggerFactory.getLogger(CaseController.class);

    private final ReadCaseworkService casework;
    private final WorkCaseService work;

    public CaseController(ReadCaseworkService casework, WorkCaseService work) {
        this.casework = casework;
        this.work = work;
    }

    @GetMapping
    public PageResponse<CaseResponse> cases(
            @RequestParam CaseStatus status,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = AlertController.DEFAULT_PAGE_SIZE)
            @Min(1) @Max(AlertController.MAX_PAGE_SIZE) int size, Viewer viewer) {
        return PageResponse.from(casework.casesWithStatus(status, new PageQuery(page, size), viewer),
                CaseResponse::from);
    }

    @GetMapping("/{caseId}")
    public CaseFileResponse caseFile(@PathVariable UUID caseId, Viewer viewer) {
        return CaseFileResponse.from(casework.caseFile(new CaseId(caseId), viewer));
    }

    /** Undecided alerts on the customer's accounts: while there is one, no supervisor approves the closure. */
    @GetMapping("/{caseId}/undecided-alerts")
    public PageResponse<AlertSummaryResponse> undecidedAlerts(
            @PathVariable UUID caseId,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = AlertController.DEFAULT_PAGE_SIZE)
            @Min(1) @Max(AlertController.MAX_PAGE_SIZE) int size, Viewer viewer) {
        return PageResponse.from(casework.undecidedAlerts(new CaseId(caseId), new PageQuery(page, size), viewer),
                AlertSummaryResponse::from);
    }

    @PostMapping
    public ResponseEntity<CaseResponse> open(@Valid @RequestBody CaseAlertRequest body, Principal analyst) {
        AmlCase opened = work.open(new AlertId(body.alertId()), staff(analyst));
        return ResponseEntity.created(URI.create(PATH + "/" + opened.id())).body(answer(opened, analyst));
    }

    @PostMapping("/{caseId}/alerts")
    public CaseResponse addAlert(@PathVariable UUID caseId, @Valid @RequestBody CaseAlertRequest body,
                                 Principal analyst) {
        return answer(work.includeAlert(new CaseId(caseId), new AlertId(body.alertId()), staff(analyst)), analyst);
    }

    /** The caller takes the case on, or over; nobody assigns a case to somebody else. */
    @PostMapping("/{caseId}/assignment")
    public CaseResponse assign(@PathVariable UUID caseId, Principal analyst) {
        return answer(work.assign(new CaseId(caseId), staff(analyst)), analyst);
    }

    @PostMapping("/{caseId}/notes")
    public CaseResponse addNote(@PathVariable UUID caseId, @Valid @RequestBody CaseNoteRequest body,
                                Principal analyst) {
        return answer(work.recordNote(new CaseId(caseId), JustificationNote.of(body.note()), staff(analyst)), analyst);
    }

    @PostMapping("/{caseId}/closure-proposal")
    public CaseResponse proposeClosure(@PathVariable UUID caseId, @Valid @RequestBody ProposeClosureRequest body,
                                       Principal analyst) {
        return answer(work.proposeClosure(new CaseId(caseId), body.outcome(), body.reasonCode(),
                JustificationNote.of(body.note()), staff(analyst)), analyst);
    }

    private static StaffId staff(Principal analyst) {
        return new StaffId(analyst.getName());
    }

    private static CaseResponse answer(AmlCase changed, Principal analyst) {
        LOG.info("Case {} is {} at version {}, changed by {}", changed.id(), changed.status(), changed.version(),
                analyst.getName());
        return CaseResponse.from(changed);
    }
}
