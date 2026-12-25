package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep;
import java.util.List;

/** This service's record of every step of the monitoring's cases, append-only. */
public interface CaseSteps {

    /** Adds it, unless the same event is on record. */
    void add(CaseStep step);

    List<CaseStep> all();
}
