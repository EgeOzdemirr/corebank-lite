package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One of a control's tests that its source could not answer, named by the code of the findings it makes. The other
 * tests' findings stand; the control is not effective or without a verdict, never effective.
 *
 * @param latest when the latest event it could not judge happened; empty if it is not about single events
 */
public record UnavailableTest(String test, UnavailableReason reason, Optional<Instant> latest) {

    public UnavailableTest {
        Objects.requireNonNull(test, "test");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(latest, "latest");
    }

    public UnavailableTest(String test, UnavailableReason reason) {
        this(test, reason, Optional.empty());
    }

    boolean isBefore(AuditPeriod period) {
        return latest.filter(at -> at.isBefore(period.startsAt())).isPresent();
    }
}
