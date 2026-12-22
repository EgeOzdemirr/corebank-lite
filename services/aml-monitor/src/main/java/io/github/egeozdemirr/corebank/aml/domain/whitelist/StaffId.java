package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import java.util.Objects;

/** A member of the AML staff, by user id. System actors ({@code system:<job>}, ADR-0008) decide nothing here. */
public record StaffId(String value) {

    private static final int MAXIMUM_LENGTH = 64;
    private static final String SYSTEM_PREFIX = "system:";

    public StaffId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank() || value.length() > MAXIMUM_LENGTH || value.startsWith(SYSTEM_PREFIX)) {
            throw new IllegalArgumentException("A staff id is a user's id of 1 to " + MAXIMUM_LENGTH + " characters");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
