package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/** A proposal the whitelist's rules refuse. The message never quotes the note. */
public final class InvalidWhitelistProposalException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public InvalidWhitelistProposalException(String errorCode, String message) {
        super(ErrorCategory.RULE_VIOLATION, errorCode, message);
    }
}
