package io.github.egeozdemirr.corebank.transfer.application;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The client's {@code Idempotency-Key}: the same key from the same user means "the same request" for 24 hours
 * (ADR-0006). A UUID is the recommended value.
 */
public record IdempotencyKey(String value) {

    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    public IdempotencyKey {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new IdempotencyRejectedException(IdempotencyRejectedException.Reason.KEY_INVALID);
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
