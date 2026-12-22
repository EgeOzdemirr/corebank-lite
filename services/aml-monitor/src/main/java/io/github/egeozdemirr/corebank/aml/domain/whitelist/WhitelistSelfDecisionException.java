package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/** Maker-checker (K15): nobody decides on their own proposal. */
public final class WhitelistSelfDecisionException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public WhitelistSelfDecisionException() {
        super(ErrorCategory.FORBIDDEN, "WHITELIST_SELF_DECISION",
                "A whitelist entry is decided by someone other than its proposer");
    }
}
