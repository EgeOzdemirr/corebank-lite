package io.github.egeozdemirr.corebank.itgc.domain.privileged;

import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A privileged account as its system shows it. The details say what a privilege reaches, such as the databases a login
 * role connects to; they are for the report and are not compared with the declaration.
 */
public record PrivilegedAccount(AccountSystem system, Subject subject, boolean enabled, Set<String> privileges,
                                Map<String, String> details) {

    public PrivilegedAccount {
        Objects.requireNonNull(system, "system");
        Objects.requireNonNull(subject, "subject");
        privileges = Set.copyOf(privileges);
        details = Map.copyOf(details);
    }
}
