package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Objects;

/**
 * What ran: the control, the version of its test, and the versioned data it judged by, such as "sod-matrix v2". A
 * verdict names all three, so it can be understood after any of them has changed.
 */
public record ControlDefinition(ControlId id, int version, String basis) {

    private static final int FIRST_VERSION = 1;

    public ControlDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(basis, "basis");
        if (version < FIRST_VERSION || basis.isBlank()) {
            throw new IllegalArgumentException(id + " needs a version and what it judges by");
        }
    }
}
