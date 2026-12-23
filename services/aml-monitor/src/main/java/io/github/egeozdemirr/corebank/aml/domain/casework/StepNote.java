package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import java.util.Objects;

/** A note and the number of the step it was written with. */
public record StepNote(int step, JustificationNote note) {

    public StepNote {
        Objects.requireNonNull(note, "note");
    }
}
