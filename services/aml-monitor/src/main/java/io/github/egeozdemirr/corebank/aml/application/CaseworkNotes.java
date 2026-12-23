package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Reads the notes of dismissals and cases; {@link RevealCaseDataService} alone does (ADR-0030). */
public interface CaseworkNotes {

    Optional<JustificationNote> ofDismissal(AlertId alert);

    /** The notes of the case's steps, first step first. */
    List<StepNote> ofCase(CaseId id);

    /** A note and the number of the step it was written with. */
    record StepNote(int step, JustificationNote note) {

        public StepNote {
            Objects.requireNonNull(note, "note");
        }
    }
}
