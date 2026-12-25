package io.github.egeozdemirr.corebank.itgc.domain.change;

import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * How a change may reach the protected branch, and the tests of ITGC-CM-01 against it: through a pull request that
 * somebody else approved and whose required checks were green when it was merged. The branch's own rules must be the
 * declared ones, or the checks judged here are not the ones a merge waits for.
 */
public record ChangePolicy(int version, String branch, Set<String> branchRules, List<RequiredCheck> requiredChecks) {

    public static final String CHANGE_WITHOUT_PULL_REQUEST = "CHANGE_WITHOUT_PULL_REQUEST";
    public static final String NO_INDEPENDENT_APPROVAL = "NO_INDEPENDENT_APPROVAL";
    public static final String SELF_APPROVED = "SELF_APPROVED";
    public static final String REQUIRED_CHECK_NOT_GREEN = "REQUIRED_CHECK_NOT_GREEN";
    public static final String BRANCH_RULES_DIFFER = "BRANCH_RULES_DIFFER";
    /** Only whoever may change the rules sees who may bypass them, so this test never has an answer. */
    public static final String BYPASS_ALLOWED = "BYPASS_ALLOWED";
    private static final String BRANCH_RULE = "BRANCH_RULE";

    public ChangePolicy {
        Objects.requireNonNull(branch, "branch");
        branchRules = Set.copyOf(branchRules);
        requiredChecks = List.copyOf(requiredChecks);
        if (version <= 0) {
            throw new IllegalArgumentException("the change policy needs a version");
        }
        if (branchRules.isEmpty() || requiredChecks.isEmpty()) {
            throw new IllegalArgumentException("the change policy needs branch rules and required checks");
        }
        if (namesOf(requiredChecks).size() != requiredChecks.size()) {
            throw new IllegalArgumentException("the change policy names a required check twice");
        }
    }

    /** @param changes the branch's history, newest first */
    public Examination examine(List<Change> changes, BranchProtection protection) {
        List<Finding> findings = Stream.concat(changes.stream().flatMap(this::breachesOf), differencesIn(protection))
                .toList();
        return new Examination(population(changes), findings,
                List.of(new UnavailableTest(BYPASS_ALLOWED, UnavailableReason.NEEDS_WRITE_ACCESS)),
                protection.rules().stream().map(this::asEvidence).toList());
    }

    /** Whether every check the branch required when it was merged was green. */
    boolean requiredChecksPassed(MergedPullRequest pullRequest) {
        return failedChecks(pullRequest).findAny().isEmpty();
    }

    private Stream<Finding> breachesOf(Change change) {
        Subject subject = change.subject();
        return change.pullRequest()
                .map(pullRequest -> Stream.concat(approvalBreach(pullRequest, subject),
                        failedChecks(pullRequest).map(check -> new Finding(REQUIRED_CHECK_NOT_GREEN, subject, check))))
                .orElseGet(() -> Stream.of(new Finding(CHANGE_WITHOUT_PULL_REQUEST, subject,
                        "pushed by " + change.author())));
    }

    private static Stream<Finding> approvalBreach(MergedPullRequest pullRequest, Subject subject) {
        Set<String> approvers = pullRequest.approvers();
        if (approvers.stream().anyMatch(approver -> !approver.equals(pullRequest.author()))) {
            return Stream.empty();
        }
        return Stream.of(new Finding(approvers.isEmpty() ? NO_INDEPENDENT_APPROVAL : SELF_APPROVED, subject,
                "opened by " + pullRequest.author()));
    }

    private Stream<String> failedChecks(MergedPullRequest pullRequest) {
        return checksFor(pullRequest).filter(check -> !pullRequest.passed(check));
    }

    private Stream<String> checksFor(MergedPullRequest pullRequest) {
        return requiredChecks.stream().filter(check -> check.appliesTo(pullRequest)).map(RequiredCheck::name);
    }

    private Stream<Finding> differencesIn(BranchProtection protection) {
        Set<String> rules = protection.rules().stream().map(BranchRule::type).collect(Collectors.toSet());
        Set<String> checks = namesOf(requiredChecks);
        return Stream.of(
                        without(branchRules, rules).map(rule -> "missing rule: " + rule),
                        without(checks, protection.requiredChecks()).map(check -> "missing check: " + check),
                        without(protection.requiredChecks(), checks).map(check -> "undeclared check: " + check))
                .flatMap(differences -> differences)
                .map(difference -> new Finding(BRANCH_RULES_DIFFER, branchSubject(), difference));
    }

    private static Stream<String> without(Collection<String> names, Collection<String> others) {
        Set<String> rest = new TreeSet<>(names);
        rest.removeAll(others);
        return rest.stream();
    }

    private static Set<String> namesOf(List<RequiredCheck> checks) {
        return new HashSet<>(checks.stream().map(RequiredCheck::name).toList());
    }

    private Population population(List<Change> changes) {
        return new Population(changes.stream().map(this::describe).toList(), new MergeTimes(changes).bySubject());
    }

    private ExaminedItem describe(Change change) {
        SortedMap<String, String> facts = new TreeMap<>();
        facts.put("committedAt", change.committedAt().toString());
        change.pullRequest().ifPresentOrElse(pullRequest -> {
            facts.put("openedBy", pullRequest.author());
            facts.put("mergedAt", pullRequest.mergedAt().toString());
            facts.put("mergedCommit", pullRequest.headSha());
            facts.put("approvedBy", String.join(", ", pullRequest.approvers()));
            facts.put("requiredChecks", checksFor(pullRequest).collect(Collectors.joining(", ")));
            facts.put("requiredChecksNotGreen", failedChecks(pullRequest).collect(Collectors.joining(", ")));
        }, () -> facts.put("pushedBy", change.author()));
        return new ExaminedItem(change.subject(), facts);
    }

    private EvidenceLine asEvidence(BranchRule rule) {
        return new EvidenceLine(BRANCH_RULE,
                new ExaminedItem(new Subject(branchSubject().id() + ":" + rule.type(), rule.type()), rule.settings()));
    }

    private Subject branchSubject() {
        return new Subject("branch:" + branch, branch);
    }
}
