package io.github.egeozdemirr.corebank.openbanking.application;

/**
 * Where a payment's transfer stands in transfer-service, as the third party is told: waiting for a checker above the
 * approval threshold, approved, posted, failed (insufficient funds, a checker's rejection, an expired approval) or
 * reversed.
 */
public enum TransferStatus {
    CREATED,
    PENDING_APPROVAL,
    APPROVED,
    POSTED,
    FAILED,
    REVERSED
}
