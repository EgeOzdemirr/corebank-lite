package io.github.egeozdemirr.corebank.aml.domain.risk;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/**
 * No score is kept for the customer: none of their accounts has an alert, the account's opening has not arrived, or the
 * job has not run since. Names the customer by id only.
 */
public final class RiskScoreNotFoundException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public RiskScoreNotFoundException(CustomerId customer) {
        super(ErrorCategory.NOT_FOUND, "RISK_SCORE_NOT_FOUND",
                "No risk score is kept for customer " + customer.value());
    }
}
