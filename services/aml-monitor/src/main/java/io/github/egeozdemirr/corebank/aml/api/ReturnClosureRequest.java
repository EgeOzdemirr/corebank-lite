package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.casework.ReturnReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Why a supervisor sends a case back. The note never appears in {@link #toString()}. */
public record ReturnClosureRequest(
        @NotNull @Positive Integer version,
        @NotNull ReturnReason reasonCode,
        @NotBlank @Size(min = JustificationNote.MINIMUM_LENGTH, max = JustificationNote.MAXIMUM_LENGTH) String note) {

    @Override
    public String toString() {
        return "ReturnClosureRequest[version=" + version + ", reasonCode=" + reasonCode + "]";
    }
}
