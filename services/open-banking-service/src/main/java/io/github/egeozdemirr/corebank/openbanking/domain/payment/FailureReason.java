package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import java.util.Objects;
import java.util.regex.Pattern;

/** Why transfer-service refused a payment's transfer: its stable error code, such as {@code DAILY_LIMIT_EXCEEDED}. */
public record FailureReason(String code) {

    private static final Pattern FORMAT = Pattern.compile("^[A-Z][A-Z0-9_]{0,63}$");

    public FailureReason {
        Objects.requireNonNull(code, "code");
        if (!FORMAT.matcher(code).matches()) {
            throw new IllegalArgumentException("Not an error code");
        }
    }

    @Override
    public String toString() {
        return code;
    }
}
