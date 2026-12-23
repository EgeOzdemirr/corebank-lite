package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** Whose parties are opened and why; recorded in the audit trail. */
public record RevealPartiesRequest(@NotNull UUID transferId, @NotNull RevealReason reasonCode) {
}
