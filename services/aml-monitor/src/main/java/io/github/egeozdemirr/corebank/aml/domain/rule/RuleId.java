package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.util.Objects;
import java.util.regex.Pattern;

/** A monitoring rule's identifier, such as R01: stable across the rule's versions (ADR-0028). */
public record RuleId(String value) {

    private static final Pattern FORMAT = Pattern.compile("R\\d{2}");

    public RuleId {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("a rule id is R and two digits");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
