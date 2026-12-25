package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

/** What the controls read of GitHub's answers, and nothing else of them: no name or e-mail address of an author. */
final class GitHubAnswers {

    private static final String UNKNOWN = "(no GitHub account)";

    private GitHubAnswers() {
    }

    /** GitHub leaves the account out where it knows none, for example for a deleted one. */
    static String loginOf(Account account) {
        return account == null ? UNKNOWN : account.login();
    }

    record Account(String login) {
    }

    record Commit(String sha, Account author, CommitDetails commit) {
    }

    record CommitDetails(Committer committer) {
    }

    record Committer(Instant date) {
    }

    @JsonNaming(SnakeCaseStrategy.class)
    record PullRequest(int number, Account user, Instant mergedAt, String mergeCommitSha, Head head) {
    }

    record Head(String sha) {
    }

    @JsonNaming(SnakeCaseStrategy.class)
    record PullRequestReview(Account user, String state, String commitId, Instant submittedAt) {
    }

    @JsonNaming(SnakeCaseStrategy.class)
    record WorkflowRuns(int totalCount, List<WorkflowRun> workflowRuns) {
    }

    @JsonNaming(SnakeCaseStrategy.class)
    record WorkflowRun(long id, String event, String headSha) {
    }

    record WorkflowJobs(List<WorkflowJob> jobs) {
    }

    @JsonNaming(SnakeCaseStrategy.class)
    record WorkflowJob(String name, String conclusion, Instant completedAt) {
    }

    record Rule(String type, Map<String, JsonNode> parameters) {
    }
}
