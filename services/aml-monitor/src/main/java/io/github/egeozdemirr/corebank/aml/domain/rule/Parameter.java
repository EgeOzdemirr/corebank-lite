package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.util.Objects;

/** One named parameter value in its canonical text, the form a rule version's digest is computed over. */
public record Parameter(String name, String value) {

    public Parameter {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
    }

    Parameter(String name, Object value) {
        this(name, String.valueOf(Objects.requireNonNull(value, name)));
    }
}
