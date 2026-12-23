package io.github.egeozdemirr.corebank.aml.domain.staff;

import java.time.Instant;
import java.util.Objects;

/** Who of the AML staff did something, and when. */
public record StaffAction(StaffId by, Instant at) {

    public StaffAction {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(at, "at");
    }
}
