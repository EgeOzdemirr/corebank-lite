package io.github.egeozdemirr.corebank.itgc.infrastructure.sod;

import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleConflict;
import io.github.egeozdemirr.corebank.itgc.domain.sod.RoleName;
import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrix;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** The matrix in force as sod-matrix.yml writes it; the domain checks it when it is read. */
@ConfigurationProperties("corebank.itgc.sod-matrix")
record SodMatrixProperties(int version, List<Conflict> conflicts, List<String> serviceRoles) {

    SodMatrixProperties {
        conflicts = List.copyOf(conflicts);
        serviceRoles = List.copyOf(serviceRoles);
    }

    SodMatrix toMatrix() {
        return new SodMatrix(version, conflicts.stream().map(Conflict::toDomain).toList(), rolesNamed(serviceRoles));
    }

    private static List<RoleName> rolesNamed(List<String> names) {
        return names.stream().map(RoleName::new).toList();
    }

    record Conflict(List<String> roles, String reason) {

        Conflict {
            roles = List.copyOf(roles);
        }

        RoleConflict toDomain() {
            return new RoleConflict(rolesNamed(roles), reason);
        }
    }
}
