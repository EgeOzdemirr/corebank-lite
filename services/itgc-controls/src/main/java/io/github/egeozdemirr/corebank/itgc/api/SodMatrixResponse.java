package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.SodMatrixInForce;
import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleConflict;
import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleName;
import java.time.Instant;
import java.util.List;

/** A version of the matrix: the pairs of roles nobody may hold together and the roles no person may hold. */
record SodMatrixResponse(int version, Instant registeredAt, List<Conflict> conflicts, List<String> serviceRoles) {

    static SodMatrixResponse from(SodMatrixInForce inForce) {
        return new SodMatrixResponse(inForce.matrix().version(), inForce.registeredAt(),
                inForce.matrix().conflicts().stream().map(Conflict::from).toList(),
                names(inForce.matrix().serviceRoles()));
    }

    private static List<String> names(List<RoleName> roles) {
        return roles.stream().map(RoleName::value).toList();
    }

    record Conflict(List<String> roles, String reason) {

        static Conflict from(RoleConflict conflict) {
            return new Conflict(names(conflict.roles()), conflict.reason());
        }
    }
}
