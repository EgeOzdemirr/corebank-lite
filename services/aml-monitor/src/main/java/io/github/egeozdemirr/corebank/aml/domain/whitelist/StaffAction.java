package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import java.time.Instant;
import java.util.Objects;

/** Who did something to a whitelist entry, and when. */
public record StaffAction(StaffId by, Instant at) {

    public StaffAction {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(at, "at");
    }
}
