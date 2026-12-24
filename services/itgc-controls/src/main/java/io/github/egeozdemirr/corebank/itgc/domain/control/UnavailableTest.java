package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Objects;

/**
 * One of a control's tests that its source could not answer, named by the code of the findings it makes. The other
 * tests' findings stand; the control is not effective or without a verdict, never effective.
 */
public record UnavailableTest(String test, UnavailableReason reason) {

    public UnavailableTest {
        Objects.requireNonNull(test, "test");
        Objects.requireNonNull(reason, "reason");
    }
}
