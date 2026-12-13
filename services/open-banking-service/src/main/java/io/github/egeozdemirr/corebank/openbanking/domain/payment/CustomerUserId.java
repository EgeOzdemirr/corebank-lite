package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The login that authorised a payment: the subject of the customer's token. transfer-service records it as the
 * transfer's maker (ADR-0026); never a system actor (ADR-0008).
 */
public record CustomerUserId(String value) {

    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");
    private static final String SYSTEM_PREFIX = "system:";

    public CustomerUserId {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches() || value.startsWith(SYSTEM_PREFIX)) {
            throw new IllegalArgumentException("Not a user id");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
