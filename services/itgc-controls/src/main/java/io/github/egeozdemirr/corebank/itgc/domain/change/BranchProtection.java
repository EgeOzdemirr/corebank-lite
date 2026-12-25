package io.github.egeozdemirr.corebank.itgc.domain.change;

import java.util.List;
import java.util.Set;

/** The rules in force on the protected branch now, and the checks they make a merge wait for. */
public record BranchProtection(List<BranchRule> rules, Set<String> requiredChecks) {

    public BranchProtection {
        rules = List.copyOf(rules);
        requiredChecks = Set.copyOf(requiredChecks);
    }
}
