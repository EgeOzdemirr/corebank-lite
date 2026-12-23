package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A note on a case. It never appears in {@link #toString()}. */
public record CaseNoteRequest(
        @NotBlank @Size(min = JustificationNote.MINIMUM_LENGTH, max = JustificationNote.MAXIMUM_LENGTH) String note) {

    @Override
    public String toString() {
        return "CaseNoteRequest[note hidden]";
    }
}
