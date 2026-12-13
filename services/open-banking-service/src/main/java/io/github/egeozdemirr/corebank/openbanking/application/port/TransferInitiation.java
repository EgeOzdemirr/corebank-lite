package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.application.TransferOutcome;
import io.github.egeozdemirr.corebank.openbanking.application.TransferServiceUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.TransferState;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import java.util.Optional;

/**
 * transfer-service's payment initiation API (ADR-0026), called with this service's own token. Whenever the outcome is
 * not known, both methods fail with {@link TransferServiceUnavailableException}: nothing may be concluded, and the
 * same question may be asked again.
 */
public interface TransferInitiation {

    /**
     * Asks for the transfer of an AUTHORISING payment, with the payment id as idempotency key: asked again, it answers
     * with the transfer it created, as it is now.
     */
    TransferOutcome initiate(Payment payment);

    /** The transfer as it is now; empty if transfer-service knows no transfer of this service's with that id. */
    Optional<TransferState> stateOf(TransferId transfer);
}
