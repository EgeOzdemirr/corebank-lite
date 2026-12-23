package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import jakarta.validation.constraints.NotNull;

/** Why notes are opened; recorded in the audit trail. */
public record RevealRequest(@NotNull RevealReason reasonCode) {
}
