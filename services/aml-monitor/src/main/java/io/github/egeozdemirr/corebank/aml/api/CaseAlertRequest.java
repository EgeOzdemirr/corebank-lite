package io.github.egeozdemirr.corebank.aml.api;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** The alert a case is opened with, or that joins one. */
public record CaseAlertRequest(
        @NotNull UUID alertId) {
}
