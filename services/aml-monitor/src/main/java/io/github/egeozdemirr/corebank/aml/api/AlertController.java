package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.DismissAlertService;
import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.ReadCaseworkService;
import io.github.egeozdemirr.corebank.aml.application.ReadCaseworkService.AlertFile;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The alert queue for AML staff (ADR-0032). Analysts dismiss alerts here; log lines name ids and codes only. */
@RestController
@RequestMapping(AlertController.PATH)
public class AlertController {

    static final String PATH = "/api/v1/aml/alerts";
    static final int MAX_PAGE_SIZE = 100;
    static final String DEFAULT_PAGE_SIZE = "20";

    private static final Logger LOG = LoggerFactory.getLogger(AlertController.class);

    private final ReadCaseworkService casework;
    private final DismissAlertService dismissals;

    public AlertController(ReadCaseworkService casework, DismissAlertService dismissals) {
        this.casework = casework;
        this.dismissals = dismissals;
    }

    @GetMapping
    public PageResponse<AlertSummaryResponse> alerts(
            @RequestParam AlertStatus status,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) @Min(1) @Max(MAX_PAGE_SIZE) int size,
            Viewer viewer) {
        return PageResponse.from(casework.alertsWithStatus(status, new PageQuery(page, size), viewer),
                AlertSummaryResponse::from);
    }

    @GetMapping("/{alertId}")
    public AlertResponse alert(@PathVariable UUID alertId, Viewer viewer) {
        AlertFile file = casework.alert(new AlertId(alertId), viewer);
        AlertResponse response = AlertResponse.from(file.alert(), file.parties());
        LOG.info("Alert {} read by {}, parties masked", alertId, viewer.staff());
        return response;
    }

    @PostMapping("/{alertId}/dismissal")
    public DismissalResponse dismiss(@PathVariable UUID alertId, @Valid @RequestBody DismissAlertRequest body,
                                     Principal analyst) {
        Dismissal dismissal = dismissals.dismiss(new AlertId(alertId), body.reasonCode(),
                JustificationNote.of(body.note()), new StaffId(analyst.getName()));
        LOG.info("Alert {} dismissed by {} for {}", alertId, analyst.getName(), body.reasonCode());
        return DismissalResponse.from(dismissal);
    }
}
