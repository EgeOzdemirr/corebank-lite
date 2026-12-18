package io.github.egeozdemirr.corebank.aml.domain.party;

import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The beneficiary name a maker entered for a transfer (ADR-0030). Personal data, like {@link Iban}: stored only
 * encrypted and shown masked; {@link #toString()} masks it.
 */
public final class PartyName {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final String HIDDEN_PART = "***";

    private final String value;

    public PartyName(String value) {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("a name must not be blank");
        }
        this.value = value.strip();
    }

    /** The whole name, for encryption only. */
    public String value() {
        return value;
    }

    /** As a viewer sees it (ADR-0021): the first letter of each part. */
    public String masked() {
        return Arrays.stream(WHITESPACE.split(value))
                .map(part -> part.substring(0, part.offsetByCodePoints(0, 1)) + HIDDEN_PART)
                .collect(Collectors.joining(" "));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PartyName name && value.equals(name.value);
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
