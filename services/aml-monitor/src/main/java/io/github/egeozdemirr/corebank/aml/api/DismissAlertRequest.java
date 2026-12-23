package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** An analyst's dismissal: why, as a code and in words. The note never appears in {@link #toString()}. */
public record DismissAlertRequest(
        @NotNull DismissalReason reasonCode,
        @NotBlank @Size(min = JustificationNote.MINIMUM_LENGTH, max = JustificationNote.MAXIMUM_LENGTH) String note) {

    @Override
    public String toString() {
        return "DismissAlertRequest[reasonCode=" + reasonCode + "]";
    }
}
