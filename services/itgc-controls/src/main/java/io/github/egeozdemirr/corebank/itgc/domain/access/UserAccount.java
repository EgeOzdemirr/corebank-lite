package io.github.egeozdemirr.corebank.itgc.domain.access;

import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * An account of the realm with its effective realm roles, those held through a group or another role included. A
 * disabled account is one too: it keeps its roles and can be enabled again.
 */
public record UserAccount(Subject subject, AccountKind kind, boolean enabled, Set<String> realmRoles) {

    public UserAccount {
        realmRoles = Set.copyOf(realmRoles);
    }

    public boolean holds(String realmRole) {
        return realmRoles.contains(realmRole);
    }

    public ExaminedItem asExaminedItem() {
        return new ExaminedItem(subject, Map.of("kind", kind.name(), "enabled", String.valueOf(enabled),
                "realmRoles", String.join(" ", new TreeSet<>(realmRoles))));
    }
}
