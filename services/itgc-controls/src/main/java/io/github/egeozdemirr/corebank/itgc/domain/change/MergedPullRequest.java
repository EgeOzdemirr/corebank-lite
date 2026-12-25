package io.github.egeozdemirr.corebank.itgc.domain.change;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;

/**
 * A merged pull request, judged as it stood when it was merged: a review or a check that came later did not guard the
 * branch.
 */
public record MergedPullRequest(int number, String author, String headSha, Instant mergedAt, List<Review> reviews,
                                List<CheckResult> checks) {

    public MergedPullRequest {
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(headSha, "headSha");
        Objects.requireNonNull(mergedAt, "mergedAt");
        reviews = List.copyOf(reviews);
        checks = List.copyOf(checks);
    }

    /** Whoever's latest verdict before the merge approves the very commit that was merged. */
    public Set<String> approvers() {
        return reviews.stream()
                .filter(review -> review.verdict() != ReviewVerdict.NONE && !review.submittedAt().isAfter(mergedAt))
                .collect(Collectors.toMap(Review::reviewer, review -> review,
                        BinaryOperator.maxBy(Comparator.comparing(Review::submittedAt)), TreeMap::new))
                .values().stream()
                .filter(latest -> latest.verdict() == ReviewVerdict.APPROVED && latest.commitSha().equals(headSha))
                .map(Review::reviewer)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** Whether the check's last result before the merge was a success; one that never ran was none. */
    public boolean passed(String check) {
        return checks.stream()
                .filter(result -> result.check().equals(check) && !result.completedAt().isAfter(mergedAt))
                .max(Comparator.comparing(CheckResult::completedAt))
                .map(CheckResult::successful).orElse(false);
    }
}
