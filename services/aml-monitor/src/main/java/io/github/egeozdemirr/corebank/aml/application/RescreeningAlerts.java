package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;

/** Raises the alerts of a re-screening, in the transaction that marks the holder as screened (ADR-0007, ADR-0031). */
public interface RescreeningAlerts {

    void raise(SanctionsAlert alert);
}
