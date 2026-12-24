package io.github.egeozdemirr.corebank.account.api;

import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.ReadReconciliationRunsService;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP translation of the reconciliation results (ADR-0023), the auditable endpoint the project guide names for the
 * monitoring component (P4). Read-only: runs are started by the nightly job only. {@code AUDIT_READ} only, set in the
 * security configuration.
 */
@RestController
@RequestMapping(ReconciliationRunController.BASE_PATH)
@Tag(name = "Reconciliation runs")
@SecurityRequirement(name = AccountController.BEARER_TOKEN)
public class ReconciliationRunController {

    static final String BASE_PATH = "/ops/reconciliation-runs";
    static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_PAGE_SIZE = "20";

    private final ReadReconciliationRunsService service;

    public ReconciliationRunController(ReadReconciliationRunsService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List the nightly reconciliation runs, the latest first (AUDIT_READ, or "
            + "itgc-controls)")
    public ReconciliationRunPageResponse listRuns(
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return ReconciliationRunPageResponse.from(service.listRuns(new PageQuery(page, size)));
    }

    @GetMapping("/{runId}")
    @Operation(summary = "Get one reconciliation run with every difference it found (AUDIT_READ, or "
            + "itgc-controls)")
    public ReconciliationRunResponse getRun(@PathVariable UUID runId) {
        return ReconciliationRunResponse.from(service.getRun(new ReconciliationRunId(runId)));
    }
}
