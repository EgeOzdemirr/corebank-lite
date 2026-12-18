package io.github.egeozdemirr.corebank.aml.domain.alert;

import java.time.Instant;
import java.util.Objects;

/** The time a rule looked at when it matched; it never ends before it starts. */
public record DetectionWindow(Instant from, Instant until) {

    public DetectionWindow {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(until, "until");
        if (until.isBefore(from)) {
            throw new InvalidAlertException("the window ends before it starts");
        }
    }
}
