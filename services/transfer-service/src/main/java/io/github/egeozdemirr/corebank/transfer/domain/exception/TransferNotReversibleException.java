package io.github.egeozdemirr.corebank.transfer.domain.exception;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import java.io.Serial;

/** Only a POSTED transfer can be reversed: not one that is still under way, failed, or already REVERSED (ADR-0016). */
public final class TransferNotReversibleException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public TransferNotReversibleException(TransferId transferId, TransferStatus status) {
        super(ErrorCategory.CONFLICT, "TRANSFER_NOT_REVERSIBLE",
                "Transfer " + transferId + " is " + status + "; only a POSTED transfer can be reversed");
    }
}
