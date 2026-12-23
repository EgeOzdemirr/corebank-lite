package io.github.egeozdemirr.corebank.aml.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** The version of the case whose proposed closure the supervisor approves. */
public record ApproveClosureRequest(
        @NotNull @Positive Integer version) {
}
