package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.RunSpan;
import java.util.List;

/** When each control ran. */
public interface RunHistory {

    /** Every run of the control, the earliest first. */
    List<RunSpan> of(ControlId control);
}
