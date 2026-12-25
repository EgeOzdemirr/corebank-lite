package io.github.egeozdemirr.corebank.itgc.domain.review;

import io.github.egeozdemirr.corebank.itgc.domain.access.Employee;
import io.github.egeozdemirr.corebank.itgc.domain.access.HrRoster;
import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.util.Objects;
import java.util.Set;

/**
 * An account as it was when the review was opened: what a reviewer decides on.
 *
 * @param employeeId whose account it is in the human resources list; null if nobody's
 * @param title      as what they work; null with the employee
 */
public record ReviewedAccount(Subject subject, boolean enabled, Set<String> realmRoles, String employeeId,
                              String title) {

    public ReviewedAccount {
        Objects.requireNonNull(subject, "subject");
        realmRoles = Set.copyOf(realmRoles);
    }

    static ReviewedAccount of(PersonAccount person, HrRoster roster) {
        return roster.withLogin(person.login())
                .map(employee -> ownedBy(employee, person))
                .orElseGet(() -> new ReviewedAccount(person.account().subject(), person.account().enabled(),
                        person.account().realmRoles(), null, null));
    }

    private static ReviewedAccount ownedBy(Employee employee, PersonAccount person) {
        return new ReviewedAccount(person.account().subject(), person.account().enabled(),
                person.account().realmRoles(), employee.employeeId(), employee.title());
    }

    public String id() {
        return subject.id();
    }

    /** Whether the human resources list says who this is. */
    boolean isAnEmployees() {
        return employeeId != null;
    }

    /** Whether both belong to one person: an employee may have more than one account. */
    boolean hasTheSameOwnerAs(ReviewedAccount other) {
        return id().equals(other.id()) || isAnEmployees() && employeeId.equals(other.employeeId);
    }
}
