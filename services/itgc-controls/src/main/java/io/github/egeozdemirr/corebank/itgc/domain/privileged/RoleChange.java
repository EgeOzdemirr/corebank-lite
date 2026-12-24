package io.github.egeozdemirr.corebank.itgc.domain.privileged;

import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Somebody gave an account roles or took them away, as the realm's administration events tell it. */
public record RoleChange(String eventId, Instant at, Kind kind, String changedBy, String accountId,
                         Set<String> roles) {

    public static final String ROLE_CHANGE = "ROLE_CHANGE";

    public RoleChange {
        roles = Set.copyOf(roles);
    }

    /** The report's line, with logins where the realm knows them; whoever it does not know stays an id. */
    public EvidenceLine asEvidence(Map<String, String> loginsById) {
        return new EvidenceLine(ROLE_CHANGE, new ExaminedItem(
                new Subject(accountId, loginsById.getOrDefault(accountId, accountId)),
                Map.of("event", eventId, "at", at.toString(), "change", kind.name(),
                        "roles", String.join(" ", new TreeSet<>(roles)),
                        "changedBy", loginsById.getOrDefault(changedBy, changedBy))));
    }

    /** What happened to the roles. */
    public enum Kind {
        GRANTED,
        REVOKED
    }
}
