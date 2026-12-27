package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.TransferView;

/**
 * Publishes who looked at which transfers and reversals, for the audit trail (ADR-0037). Implementations store the
 * event in the caller's transaction, so nothing is shown whose record could not be stored.
 */
public interface TransferViewPublisher {

    void publish(TransferView view);
}
