package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.Objects;

/**
 * A name a list gives an entry, as the list writes it; screening normalises it (ADR-0031). A sanctions list is
 * published to be matched against, so a listed name is not masked.
 */
public record ListedName(String value) {

    private static final int MAXIMUM_LENGTH = 400;

    public ListedName {
        Objects.requireNonNull(value, "value");
        value = value.strip().replaceAll("\\s+", " ");
        if (value.isEmpty() || value.length() > MAXIMUM_LENGTH) {
            throw new InvalidSanctionsListException("A listed name must have 1 to " + MAXIMUM_LENGTH + " characters");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
