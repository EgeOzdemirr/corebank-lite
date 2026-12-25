package io.github.egeozdemirr.corebank.itgc.domain.change;

import io.github.egeozdemirr.corebank.itgc.domain.acceptance.CompensatingControl;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Which compensating controls hold for each change, tested on the commit that was merged. A change without a pull
 * request has none.
 *
 * @param qualityGateCheck the check that fails when the quality gate is red
 */
public record ChangeCompensations(ChangePolicy policy, String qualityGateCheck) {

    public ChangeCompensations {
        Objects.requireNonNull(policy, "policy");
        if (qualityGateCheck == null || qualityGateCheck.isBlank()) {
            throw new IllegalArgumentException("the quality gate needs the name of its check");
        }
    }

    public Map<Subject, Set<CompensatingControl>> holdingFor(List<Change> changes) {
        return changes.stream().filter(change -> change.pullRequest().isPresent())
                .collect(Collectors.toMap(Change::subject, change -> holding(change.pullRequest().get())));
    }

    private Set<CompensatingControl> holding(MergedPullRequest pullRequest) {
        Set<CompensatingControl> holding = EnumSet.noneOf(CompensatingControl.class);
        if (policy.requiredChecksPassed(pullRequest)) {
            holding.add(CompensatingControl.REQUIRED_CI_CHECKS);
        }
        if (pullRequest.passed(qualityGateCheck)) {
            holding.add(CompensatingControl.SONARCLOUD_QUALITY_GATE);
        }
        return holding;
    }
}
