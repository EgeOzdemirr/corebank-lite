package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.SodMatrixInForce;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The segregation of duties matrix the controls run with (ADR-0033). */
@RestController
@RequestMapping("/api/v1/itgc/sod-matrix")
class SodMatrixController {

    private final SodMatrixInForce inForce;

    SodMatrixController(SodMatrixInForce inForce) {
        this.inForce = inForce;
    }

    @GetMapping
    SodMatrixResponse read() {
        return SodMatrixResponse.from(inForce);
    }
}
