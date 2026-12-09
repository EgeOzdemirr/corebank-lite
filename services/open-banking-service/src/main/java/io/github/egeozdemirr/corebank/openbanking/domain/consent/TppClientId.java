package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidConsentException;
import java.util.regex.Pattern;

/** The third party provider's client id in Keycloak: lower case letters, digits and hyphens. */
public record TppClientId(String value) {

    private static final Pattern FORMAT = Pattern.compile("[a-z0-9][a-z0-9-]{0,62}");

    public TppClientId {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new InvalidConsentException("The third party's client id must be 1 to 63 lower case letters, digits "
                    + "or hyphens, starting with a letter or digit");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
