package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.TransferState;
import io.github.egeozdemirr.corebank.openbanking.application.TransferStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;

/** A payment's transfer as transfer-service reports it at the moment of the read. */
public record TransferResponse(TransferStatus status, String failureReason) {

    static TransferResponse from(TransferState state) {
        return new TransferResponse(state.status(), state.failure().map(FailureReason::code).orElse(null));
    }
}
