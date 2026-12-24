package io.github.egeozdemirr.corebank.itgc.domain.sod;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Two roles one person must never hold together, and why. The pair has no order: it is kept sorted, so the same
 * conflict written the other way round is equal.
 */
public record RoleConflict(List<RoleName> roles, String reason) {

    private static final int PAIR = 2;

    public RoleConflict {
        Objects.requireNonNull(reason, "reason");
        roles = List.copyOf(RoleName.sorted(roles));
        if (roles.size() != PAIR || roles.getFirst().equals(roles.getLast())) {
            throw new IllegalArgumentException("a conflict is between two different roles: " + roles);
        }
        if (reason.isBlank() || reason.lines().count() > 1) {
            throw new IllegalArgumentException("the conflict of " + roles + " needs a reason of one line");
        }
    }

    boolean concernsAnyOf(Collection<RoleName> others) {
        return roles.stream().anyMatch(others::contains);
    }
}
