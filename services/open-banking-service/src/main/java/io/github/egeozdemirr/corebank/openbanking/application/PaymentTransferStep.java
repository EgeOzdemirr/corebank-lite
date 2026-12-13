package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.TransferInitiation;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentPaymentChangeException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentNotFoundException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import java.time.Clock;
import org.springframework.stereotype.Service;

/**
 * Asks transfer-service for an AUTHORISING payment's transfer and stores its definite answer (ADR-0026). The call runs
 * outside any database transaction. When the outcome is unknown the payment stays AUTHORISING: the recovery asks
 * again with the same payment id, and transfer-service then answers with the transfer it may already have created.
 */
@Service
public class PaymentTransferStep {

    private final TransferInitiation transfers;
    private final PaymentRecorder recorder;
    private final PaymentReader reader;
    private final Clock clock;

    public PaymentTransferStep(TransferInitiation transfers, PaymentRecorder recorder, PaymentReader reader,
                            Clock clock) {
        this.transfers = transfers;
        this.recorder = recorder;
        this.reader = reader;
        this.clock = clock;
    }

    /** The payment as it is afterwards: AUTHORISED, FAILED, or still AUTHORISING if the outcome is unknown. */
    public Payment requestTransfer(Payment authorising, Actor actor) {
        TransferOutcome outcome;
        try {
            outcome = transfers.initiate(authorising);
        } catch (TransferServiceUnavailableException unknown) {
            // Not an error of this request: the payment waits for the recovery, which asks again.
            return authorising;
        }
        try {
            return recorder.recordOutcome(authorising.id(), outcome, actor, clock.instant());
        } catch (ConcurrentPaymentChangeException storedMeanwhile) {
            // The recovery stored the same answer first; transfer-service answers both with the same transfer.
            return reader.findById(authorising.id())
                    .orElseThrow(() -> new PaymentNotFoundException(authorising.id()));
        }
    }
}
