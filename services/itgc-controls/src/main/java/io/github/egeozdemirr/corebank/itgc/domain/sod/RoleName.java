package io.github.egeozdemirr.corebank.itgc.domain.sod;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/** A realm role as Keycloak names it, such as TRANSFER_APPROVE. */
public record RoleName(String value) {

    /** Possessive, so that a long value is refused without backtracking. */
    private static final Pattern FORMAT = Pattern.compile("[A-Z][A-Z0-9]*+(?:_[A-Z0-9]++)*+");

    public RoleName {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("not a role name: " + value);
        }
    }

    /** By name, so that a set of roles is written the same way whoever listed it. */
    static List<RoleName> sorted(Collection<RoleName> roles) {
        return roles.stream().sorted(Comparator.comparing(RoleName::value)).toList();
    }

    @Override
    public String toString() {
        return value;
    }
}
