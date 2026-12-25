package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import io.github.egeozdemirr.corebank.itgc.domain.change.ChangePolicy;
import io.github.egeozdemirr.corebank.itgc.domain.change.RequiredCheck;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * What ITGC-CM-01 judges by, from change-policy.yml.
 *
 * @param repository     the repository, as owner/name
 * @param branch         its protected branch
 * @param branchRules    rules GitHub must apply to the branch
 * @param requiredChecks checks a change must have passed, each from the day the branch began to require it
 */
@ConfigurationProperties("corebank.itgc.change-policy")
record ChangePolicyProperties(int version, String repository, String branch, Set<String> branchRules,
                              List<Check> requiredChecks) {

    private static final Pattern OWNER_AND_NAME = Pattern.compile("[A-Za-z0-9-]+/[A-Za-z0-9._-]+");

    ChangePolicyProperties {
        Objects.requireNonNull(branch, "branch");
        branchRules = Set.copyOf(branchRules);
        requiredChecks = List.copyOf(requiredChecks);
        if (!OWNER_AND_NAME.matcher(repository).matches()) {
            throw new IllegalArgumentException("corebank.itgc.change-policy.repository must be owner/name");
        }
    }

    ChangePolicy toPolicy() {
        return new ChangePolicy(version, branch, branchRules, requiredChecks.stream()
                .map(check -> new RequiredCheck(check.name(), check.requiredFrom())).toList());
    }

    record Check(String name, Instant requiredFrom) {
    }
}
