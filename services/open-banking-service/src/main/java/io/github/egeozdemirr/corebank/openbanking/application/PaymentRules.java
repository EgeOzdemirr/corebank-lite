package io.github.egeozdemirr.corebank.openbanking.application;

import java.time.Duration;
import java.util.Objects;

/**
 * Time limits of payments, from configuration (ADR-0026).
 *
 * @param authorisationWindow   how long a received payment waits for the customer's answer; the consents' window
 * @param transferRecoveryAfter how long an AUTHORISING payment is left to the request that asked transfer-service
 *                              before the job asks again; longer than that request's deadline
 */
public record PaymentRules(Duration authorisationWindow, Duration transferRecoveryAfter) {

    public PaymentRules {
        Objects.requireNonNull(authorisationWindow, "authorisationWindow");
        Objects.requireNonNull(transferRecoveryAfter, "transferRecoveryAfter");
        if (authorisationWindow.isNegative() || authorisationWindow.isZero() || transferRecoveryAfter.isNegative()
                || transferRecoveryAfter.isZero()) {
            throw new IllegalArgumentException("Payment time limits must be positive");
        }
    }
}
