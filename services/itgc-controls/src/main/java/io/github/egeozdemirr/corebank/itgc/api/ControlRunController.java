package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunQueryService;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The controls' runs and findings (ADR-0033), read only: nobody starts, changes or dismisses anything here. */
@RestController
@RequestMapping("/api/v1/itgc")
class ControlRunController {

    private static final String DEFAULT_LIMIT = "20";
    private static final int MAX_LIMIT = 100;

    private final ControlRunQueryService queries;

    ControlRunController(ControlRunQueryService queries) {
        this.queries = queries;
    }

    /** The latest runs, newest first. */
    @GetMapping("/control-runs")
    ControlRunListResponse latest(
            @RequestParam(required = false) @Pattern(regexp = "ITGC-[A-Z]{2,3}-[0-9]{2}") String control,
            @RequestParam(defaultValue = DEFAULT_LIMIT) @Min(1) @Max(MAX_LIMIT) int limit) {
        return ControlRunListResponse.from(queries.latest(control == null ? null : new ControlId(control), limit));
    }

    /** One run with its findings and the auditor's sample. */
    @GetMapping("/control-runs/{id}")
    ControlRunResponse get(@PathVariable UUID id) {
        return ControlRunResponse.from(queries.get(id));
    }

    /** Every finding followed from run to run until it was resolved, the open ones first. */
    @GetMapping("/findings")
    FindingListResponse findings() {
        return FindingListResponse.from(queries.trackedFindings());
    }
}
