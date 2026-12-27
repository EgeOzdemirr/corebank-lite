package io.github.egeozdemirr.corebank.aml.domain.viewing;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/** The caller did not say why they look, or gave a reason that is not theirs to give (ADR-0038). */
public final class ViewReasonException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    private ViewReasonException(String errorCode, String message) {
        super(ErrorCategory.INVALID_REQUEST, errorCode, message);
    }

    /** Says nothing about whether what was asked for exists. */
    static ViewReasonException required() {
        return new ViewReasonException("VIEW_REASON_REQUIRED",
                "Say why you look: only a case that is assigned to you needs no reason");
    }

    static ViewReasonException notYours(ViewReason reason) {
        return new ViewReasonException("VIEW_REASON_NOT_ALLOWED", reason + " is not a reason you can give");
    }
}
