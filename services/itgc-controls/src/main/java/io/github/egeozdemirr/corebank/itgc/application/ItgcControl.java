package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;

/**
 * One IT general control (ADR-0033). A new control is a new implementation: the schedule, the record, the sample and
 * the event come with it.
 */
public interface ItgcControl {

    ControlDefinition definition();

    /** What holds when the control is effective, in a few words for its report. */
    String title();

    /**
     * Reads the source and tests its whole population.
     *
     * @throws io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException if it cannot be read
     */
    Examination examine();
}
