package io.github.egeozdemirr.corebank.itgc.domain.access;

import io.github.egeozdemirr.corebank.itgc.domain.control.Sha256;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The human resources list the accounts are compared with: everybody who works here or has, by login. */
public final class HrRoster {

    private static final int VERSION_LENGTH = 12;

    private final Map<String, Employee> byLogin;

    public HrRoster(List<Employee> employees) {
        if (employees.isEmpty()) {
            throw new IllegalArgumentException("the human resources list is empty");
        }
        this.byLogin = employees.stream().collect(Collectors.toMap(Employee::login, Function.identity(),
                HrRoster::refuseSecond));
    }

    private static Employee refuseSecond(Employee first, Employee second) {
        throw new IllegalArgumentException(first.employeeId() + " and " + second.employeeId() + " have the same login");
    }

    public Optional<Employee> withLogin(String login) {
        return Optional.ofNullable(byLogin.get(login));
    }

    /** Whoever is in the list is staff in any group; everybody else is unless they are a customer. */
    public boolean isStaff(PersonAccount person) {
        return !person.customer() || byLogin.containsKey(person.login());
    }

    public Collection<Employee> employees() {
        return List.copyOf(byLogin.values());
    }

    /** The start of the SHA-256 of all lines, in any order. */
    public String version() {
        return Sha256.hex(byLogin.values().stream().map(employee -> String.join("|", employee.employeeId(),
                        employee.login(), employee.title(), employee.status().name())).sorted()
                .collect(Collectors.joining("\n"))).substring(0, VERSION_LENGTH);
    }
}
