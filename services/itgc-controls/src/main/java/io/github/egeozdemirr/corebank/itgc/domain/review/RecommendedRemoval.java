package io.github.egeozdemirr.corebank.itgc.domain.review;

import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import java.util.Set;
import java.util.UUID;

/** The latest decision on an account, where it was to remove its access: which roles, and in which review. */
public record RecommendedRemoval(UUID reviewId, String accountId, Set<String> realmRoles) {

    public static final String REVIEWED_ACCESS_NOT_REMOVED = "REVIEWED_ACCESS_NOT_REMOVED";

    public RecommendedRemoval {
        realmRoles = Set.copyOf(realmRoles);
    }

    /** A disabled account is no way in; an enabled one must have lost every role the reviewer saw. */
    public boolean isOutstandingFor(PersonAccount person) {
        return person.id().equals(accountId) && person.account().enabled()
                && (realmRoles.isEmpty() || realmRoles.stream().anyMatch(person.account()::holds));
    }

    /** The review names the finding, so it stays the same one while roles are taken away one by one. */
    public Finding about(PersonAccount person) {
        return new Finding(REVIEWED_ACCESS_NOT_REMOVED, person.account().subject(),
                "removal decided in review " + reviewId);
    }
}
