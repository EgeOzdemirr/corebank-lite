package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import java.time.Duration;
import java.util.Objects;

/**
 * Time limits of a consent, from configuration.
 *
 * @param authorisationWindow how long a received consent waits for the customer's answer before it expires
 * @param maximumValidity     the longest validity a third party may ask for, counted from receipt
 */
public record ConsentRules(Duration authorisationWindow, Duration maximumValidity) {

    public ConsentRules {
        requirePositive(authorisationWindow, "authorisationWindow");
        requirePositive(maximumValidity, "maximumValidity");
        if (authorisationWindow.compareTo(maximumValidity) >= 0) {
            throw new IllegalArgumentException("The authorisation window must be shorter than the maximum validity");
        }
    }

    private static void requirePositive(Duration duration, String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
