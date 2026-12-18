package io.github.egeozdemirr.corebank.aml.domain.party;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A Turkish IBAN of a transfer's party (ADR-0030). Personal data: stored only encrypted, searched only by its keyed
 * hash, and shown masked unless someone with a reason opens it. {@link #toString()} masks it, so a log or an exception
 * message never carries it whole.
 */
public final class Iban {

    private static final Pattern TURKISH_IBAN = Pattern.compile("TR[0-9]{24}");
    private static final int VISIBLE_DIGITS = 4;
    private static final String HIDDEN = "TR** **** **** **** **** ** ";

    private final String value;

    public Iban(String value) {
        Objects.requireNonNull(value, "value");
        if (!TURKISH_IBAN.matcher(value).matches()) {
            throw new IllegalArgumentException("not a Turkish IBAN");
        }
        this.value = value;
    }

    /** The whole IBAN, for encryption and the keyed hash only. */
    public String value() {
        return value;
    }

    /** As a viewer sees it (ADR-0021): only the last four digits, as in customer notifications. */
    public String masked() {
        return HIDDEN + value.substring(value.length() - VISIBLE_DIGITS);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Iban iban && value.equals(iban.value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return masked();
    }
}
