package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.casework.ReviewVerdict;
import jakarta.validation.constraints.NotNull;

/** A supervisor's verdict on a sampled dismissal. */
public record ReviewDismissalRequest(
        @NotNull ReviewVerdict verdict) {
}
