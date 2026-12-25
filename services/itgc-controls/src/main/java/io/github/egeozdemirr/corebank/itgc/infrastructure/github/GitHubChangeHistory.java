package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import io.github.egeozdemirr.corebank.itgc.application.ChangeHistory;
import io.github.egeozdemirr.corebank.itgc.domain.change.BranchProtection;
import io.github.egeozdemirr.corebank.itgc.domain.change.Change;
import io.github.egeozdemirr.corebank.itgc.domain.change.MergedPullRequest;
import io.github.egeozdemirr.corebank.itgc.domain.change.Review;
import io.github.egeozdemirr.corebank.itgc.domain.change.ReviewVerdict;
import io.github.egeozdemirr.corebank.itgc.infrastructure.github.GitHubAnswers.Commit;
import io.github.egeozdemirr.corebank.itgc.infrastructure.github.GitHubAnswers.PullRequest;
import io.github.egeozdemirr.corebank.itgc.infrastructure.github.GitHubAnswers.PullRequestReview;
import io.github.egeozdemirr.corebank.itgc.infrastructure.github.GitHubCheckResults.PullRequestRuns;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.core.ParameterizedTypeReference;

/**
 * The branch's history from GitHub. A pull request made a commit only if GitHub names that commit as its merge: a
 * commit pushed past the pull request it also belongs to is not covered by it.
 */
class GitHubChangeHistory implements ChangeHistory {

    private static final ParameterizedTypeReference<List<Commit>> COMMITS = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<List<PullRequest>> PULL_REQUESTS =
            new ParameterizedTypeReference<>() {
            };
    private static final ParameterizedTypeReference<List<PullRequestReview>> REVIEWS =
            new ParameterizedTypeReference<>() {
            };

    private final GitHubReader github;
    private final GitHubBranchRules branchRules;
    private final GitHubCheckResults checkResults;
    private final String branch;

    GitHubChangeHistory(GitHubReader github, GitHubBranchRules branchRules, GitHubCheckResults checkResults,
                        String branch) {
        this.github = github;
        this.branchRules = branchRules;
        this.checkResults = checkResults;
        this.branch = branch;
    }

    @Override
    public BranchProtection protection() {
        return branchRules.of(branch);
    }

    /**
     * Commits first: whatever is merged while the rest is read belongs to the next run. They keep GitHub's order,
     * newest first, which dates a push without a pull request.
     */
    @Override
    public List<Change> changes() {
        Collection<Commit> commits = github.pages(COMMITS, "/commits?sha={branch}", branch).stream()
                .flatMap(List::stream).collect(Collectors.toMap(Commit::sha, commit -> commit, (one, same) -> one,
                        LinkedHashMap::new)).values();
        Map<String, PullRequest> pullRequests = mergedPullRequests();
        PullRequestRuns runs = checkResults.pullRequestRuns();
        return commits.stream().map(commit -> new Change(commit.sha(), GitHubAnswers.loginOf(commit.author()),
                commit.commit().committer().date(),
                Optional.ofNullable(pullRequests.get(commit.sha())).map(made -> merged(made, runs)))).toList();
    }

    private Map<String, PullRequest> mergedPullRequests() {
        return github.pages(PULL_REQUESTS, "/pulls?state=closed&base={branch}&sort=created&direction=asc", branch)
                .stream().flatMap(List::stream)
                .filter(pullRequest -> pullRequest.mergedAt() != null)
                .collect(Collectors.toMap(PullRequest::mergeCommitSha, pullRequest -> pullRequest,
                        (one, same) -> one));
    }

    private MergedPullRequest merged(PullRequest pullRequest, PullRequestRuns runs) {
        String headSha = pullRequest.head().sha();
        return new MergedPullRequest(pullRequest.number(), GitHubAnswers.loginOf(pullRequest.user()), headSha,
                pullRequest.mergedAt(), reviewsOf(pullRequest.number()),
                checkResults.on(headSha, runs));
    }

    private List<Review> reviewsOf(int pullRequest) {
        return github.pages(REVIEWS, "/pulls/{number}/reviews", pullRequest).stream().flatMap(List::stream)
                .filter(review -> review.submittedAt() != null && review.commitId() != null)
                .map(review -> new Review(GitHubAnswers.loginOf(review.user()), verdictOf(review.state()),
                        review.commitId(), review.submittedAt())).toList();
    }

    private static ReviewVerdict verdictOf(String state) {
        return switch (state) {
            case "APPROVED" -> ReviewVerdict.APPROVED;
            case "CHANGES_REQUESTED", "DISMISSED" -> ReviewVerdict.NOT_APPROVED;
            default -> ReviewVerdict.NONE;
        };
    }
}
