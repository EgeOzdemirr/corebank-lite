package io.github.egeozdemirr.corebank.aml.application;

/**
 * Announces who looked at what, for the audit trail (ADR-0038). Implementations store the event in the caller's
 * transaction, so nothing is shown whose record could not be stored.
 */
public interface ViewEvents {

    void viewed(AmlView view);
}
