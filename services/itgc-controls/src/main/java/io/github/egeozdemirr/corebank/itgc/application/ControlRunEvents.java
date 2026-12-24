package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;

/** Announces results to the audit trail, in the transaction that stores them (ADR-0007). */
public interface ControlRunEvents {

    void completed(ControlRun run);
}
