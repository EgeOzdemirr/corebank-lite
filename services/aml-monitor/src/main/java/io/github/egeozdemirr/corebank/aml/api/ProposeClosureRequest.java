package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The outcome an analyst proposes and why. The note never appears in {@link #toString()}. */
public record ProposeClosureRequest(
        @NotNull ClosureOutcome outcome,
        @NotNull ClosureReason reasonCode,
        @NotBlank @Size(min = JustificationNote.MINIMUM_LENGTH, max = JustificationNote.MAXIMUM_LENGTH) String note) {

    @Override
    public String toString() {
        return "ProposeClosureRequest[outcome=" + outcome + ", reasonCode=" + reasonCode + "]";
    }
}
