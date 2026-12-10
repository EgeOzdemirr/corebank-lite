package io.github.egeozdemirr.corebank.openbanking.application;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * An account's IBAN as account-service reports it, passed to the third party in the account list and nowhere else:
 * never stored, logged, measured or put in a trace (ADR-0026). {@link #toString()} masks it, so a log line or an
 * exception message that names this object shows only the last four characters.
 */
public final class Iban {

    private static final Pattern FORMAT = Pattern.compile("^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$");
    private static final int VISIBLE_CHARACTERS = 4;

    private final String value;

    public Iban(String value) {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("Not an IBAN");
        }
        this.value = value;
    }

    public String value() {
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Iban iban && iban.value.equals(value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return "****" + value.substring(value.length() - VISIBLE_CHARACTERS);
    }
}
