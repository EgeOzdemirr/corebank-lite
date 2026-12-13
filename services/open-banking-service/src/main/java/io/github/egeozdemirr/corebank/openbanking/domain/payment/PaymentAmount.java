package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidPaymentException;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Objects;

/** What a payment moves: a positive amount with exactly two fraction digits, never a float, and its currency. */
public record PaymentAmount(BigDecimal value, Currency currency) {

    public static final int SCALE = 2;

    public PaymentAmount {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(currency, "currency");
        if (value.scale() != SCALE || value.signum() <= 0) {
            throw new InvalidPaymentException("A payment's amount is positive, with exactly " + SCALE
                    + " fraction digits");
        }
    }
}
