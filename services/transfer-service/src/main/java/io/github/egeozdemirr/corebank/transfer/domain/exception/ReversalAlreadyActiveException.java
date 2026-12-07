package io.github.egeozdemirr.corebank.transfer.domain.exception;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.io.Serial;

/**
 * A transfer has at most one reversal waiting for a checker or for its posting (ADR-0016). A rejected one does not
 * count, so after a rejection a new request is accepted.
 */
public final class ReversalAlreadyActiveException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String ERROR_CODE = "REVERSAL_ALREADY_ACTIVE";

    public ReversalAlreadyActiveException(TransferId transferId) {
        super(ErrorCategory.CONFLICT, ERROR_CODE, message(transferId));
    }

    /** The database's partial unique index refused a second active reversal that slipped past the check. */
    public ReversalAlreadyActiveException(TransferId transferId, Throwable cause) {
        super(ErrorCategory.CONFLICT, ERROR_CODE, message(transferId), cause);
    }

    private static String message(TransferId transferId) {
        return "Transfer " + transferId + " already has a reversal that is pending approval or approved";
    }
}
