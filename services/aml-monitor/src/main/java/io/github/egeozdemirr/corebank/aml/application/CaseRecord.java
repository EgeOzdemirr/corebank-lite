package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import java.util.Optional;

/** Where the steps of cases are written. A step is only ever added (ADR-0032). */
public interface CaseRecord {

    /** Stores the case as it is after the step, the step, and the note its author gave, if any. */
    void add(CaseChange change, Optional<JustificationNote> note);
}
