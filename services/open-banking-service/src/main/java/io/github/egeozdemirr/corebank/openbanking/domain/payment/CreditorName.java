package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidPaymentException;
import java.util.Objects;

/**
 * The payee's name as the third party sent it, at most as long as transfer-service accepts. Personal data: stored only
 * encrypted and erased when the payment is final (ADR-0026, ADR-0014); {@link #toString()} does not show it.
 */
public final class CreditorName {

    public static final int MAX_LENGTH = 140;

    private final String value;

    public CreditorName(String value) {
        Objects.requireNonNull(value, "value");
        String stripped = value.strip();
        if (stripped.isEmpty() || stripped.length() > MAX_LENGTH) {
            throw new InvalidPaymentException("The payee's name has 1 to " + MAX_LENGTH + " characters");
        }
        this.value = stripped;
    }

    public String value() {
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CreditorName name && name.value.equals(value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return "CreditorName[hidden]";
    }
}
