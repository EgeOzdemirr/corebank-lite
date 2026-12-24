package io.github.egeozdemirr.corebank.itgc.domain.sod;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One version of the segregation of duties matrix (ADR-0033): the pairs of roles one person must never hold together,
 * and the service roles no person may hold at all. Both are kept sorted, so the same content is equal however the
 * file orders it.
 */
public record SodMatrix(int version, List<RoleConflict> conflicts, List<RoleName> serviceRoles) {

    private static final Comparator<RoleConflict> BY_ROLES = Comparator
            .comparing((RoleConflict conflict) -> conflict.roles().getFirst().value())
            .thenComparing(conflict -> conflict.roles().getLast().value());
    private static final int FIRST_VERSION = 1;

    public SodMatrix {
        if (version < FIRST_VERSION) {
            throw new IllegalArgumentException("a matrix version is positive: " + version);
        }
        if (conflicts.isEmpty()) {
            throw new IllegalArgumentException("a matrix without conflicts would find nothing");
        }
        requireDistinct(conflicts.stream().map(RoleConflict::roles).toList());
        requireDistinct(serviceRoles);
        requireNoServiceRoleIn(conflicts, serviceRoles);
        conflicts = List.copyOf(conflicts.stream().sorted(BY_ROLES).toList());
        serviceRoles = List.copyOf(RoleName.sorted(serviceRoles));
    }

    /** One line per conflict and service role, in a fixed order: what a registered version is compared by. */
    public String canonicalText() {
        Stream<String> pairs = conflicts.stream().map(conflict -> "conflict=%s,%s: %s"
                .formatted(conflict.roles().getFirst(), conflict.roles().getLast(), conflict.reason()));
        Stream<String> services = serviceRoles.stream().map(role -> "service-role=" + role);
        return Stream.concat(pairs, services).collect(Collectors.joining("\n"));
    }

    private static void requireDistinct(Collection<?> elements) {
        if (new HashSet<>(elements).size() != elements.size()) {
            throw new IllegalArgumentException("the matrix names something twice: " + elements);
        }
    }

    private static void requireNoServiceRoleIn(List<RoleConflict> conflicts, List<RoleName> serviceRoles) {
        if (conflicts.stream().anyMatch(conflict -> conflict.concernsAnyOf(serviceRoles))) {
            throw new IllegalArgumentException("a service role is refused to every person; it needs no conflict");
        }
    }
}
