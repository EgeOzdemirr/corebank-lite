package io.github.egeozdemirr.corebank.itgc.domain.privileged;

import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * A privileged account the bank knows and wants: who answers for it, why it exists, and the most it may hold. All of it
 * is on one line in the report.
 */
public record DeclaredAccount(AccountSystem system, String account, String owner, String justification,
                              Set<String> privileges) {

    public DeclaredAccount {
        Objects.requireNonNull(system, "system");
        requireOneLine(account, "account");
        requireOneLine(owner, "owner");
        requireOneLine(justification, "justification");
        privileges = Set.copyOf(privileges);
    }

    String canonicalText() {
        return String.join("|", system.name(), account, owner, justification,
                String.join(",", new TreeSet<>(privileges)));
    }

    private static void requireOneLine(String text, String name) {
        if (text == null || text.isBlank() || text.lines().count() > 1) {
            throw new IllegalArgumentException("a declared account needs its " + name + " in one line");
        }
    }
}
