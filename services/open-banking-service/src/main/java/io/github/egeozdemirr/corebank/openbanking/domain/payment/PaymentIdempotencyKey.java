package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidPaymentException;
import java.util.Objects;
import java.util.regex.Pattern;

/** The third party's {@code Idempotency-Key}: a repeated request with it returns the payment it created. */
public record PaymentIdempotencyKey(String value) {

    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    public PaymentIdempotencyKey {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new InvalidPaymentException("The Idempotency-Key has 1 to 64 letters, digits, '_' or '-'");
        }
    }
}
