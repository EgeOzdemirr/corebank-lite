package io.github.egeozdemirr.corebank.itgc.domain.sod;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import java.util.List;
import java.util.stream.Stream;

/**
 * The test of ITGC-SOD-01 on every account of the realm: nobody holds two roles the matrix keeps apart, not even a
 * service, and no person holds a service role.
 */
public final class SodEvaluation {

    public static final String CONFLICTING_ROLES = "CONFLICTING_ROLES";
    public static final String SERVICE_ROLE_HELD_BY_PERSON = "SERVICE_ROLE_HELD_BY_PERSON";

    private final SodMatrix matrix;

    public SodEvaluation(SodMatrix matrix) {
        this.matrix = matrix;
    }

    public Examination examine(List<UserAccount> accounts) {
        return new Examination(new Population(accounts.stream().map(UserAccount::asExaminedItem).toList()),
                accounts.stream().flatMap(this::breachesOf).toList());
    }

    private Stream<Finding> breachesOf(UserAccount account) {
        return Stream.concat(conflictsOf(account), serviceRolesOf(account));
    }

    private Stream<Finding> conflictsOf(UserAccount account) {
        return matrix.conflicts().stream()
                .filter(conflict -> conflict.roles().stream().allMatch(role -> account.holds(role.value())))
                .map(conflict -> new Finding(CONFLICTING_ROLES, account.subject(),
                        conflict.roles().getFirst() + " + " + conflict.roles().getLast()));
    }

    private Stream<Finding> serviceRolesOf(UserAccount account) {
        if (account.kind() != AccountKind.PERSON) {
            return Stream.empty();
        }
        return matrix.serviceRoles().stream()
                .filter(role -> account.holds(role.value()))
                .map(role -> new Finding(SERVICE_ROLE_HELD_BY_PERSON, account.subject(), role.value()));
    }
}
