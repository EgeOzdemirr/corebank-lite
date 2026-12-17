package io.github.egeozdemirr.corebank.generator.domain;

import java.util.Objects;

/** A person's user id. Never starts with {@code system:}, which names scheduled jobs (ADR-0008). */
public record UserId(String value) {

    private static final String SYSTEM_PREFIX = "system:";

    public UserId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank() || value.startsWith(SYSTEM_PREFIX)) {
            throw new IllegalArgumentException("A user id is not blank and never names a system actor");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
