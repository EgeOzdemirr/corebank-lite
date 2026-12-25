package io.github.egeozdemirr.corebank.itgc.domain.access;

import java.util.Objects;

/** A line of the human resources list: whose login it is, as what they work, and whether they still do. */
public record Employee(String employeeId, String login, String title, EmploymentStatus status) {

    public Employee {
        requireText(employeeId, "employeeId");
        requireText(login, "login");
        requireText(title, "title");
        Objects.requireNonNull(status, "status");
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("an employee needs a " + name);
        }
    }
}
