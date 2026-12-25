package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.ControlOverviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The controls in operation and how regularly each ran in the audit period (ADR-0033). */
@RestController
@RequestMapping("/api/v1/itgc/controls")
class ControlOverviewController {

    private final ControlOverviewService controls;

    ControlOverviewController(ControlOverviewService controls) {
        this.controls = controls;
    }

    @GetMapping
    ControlOverviewResponse overview() {
        return ControlOverviewResponse.from(controls.overview());
    }
}
