package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;

/** Where dismissals are stored, each with its analyst's note. */
public interface Dismissals {

    void add(Dismissal dismissal, JustificationNote note);

    /** Stores the verdict of the review. */
    void addReview(Dismissal reviewed);
}
