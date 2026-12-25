package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import io.github.egeozdemirr.corebank.itgc.domain.change.CheckResult;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.infrastructure.github.GitHubAnswers.WorkflowJob;
import io.github.egeozdemirr.corebank.itgc.infrastructure.github.GitHubAnswers.WorkflowJobs;
import io.github.egeozdemirr.corebank.itgc.infrastructure.github.GitHubAnswers.WorkflowRun;
import io.github.egeozdemirr.corebank.itgc.infrastructure.github.GitHubAnswers.WorkflowRuns;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.ParameterizedTypeReference;

/**
 * Results of the checks on a pull request's commit: the jobs of its workflow runs, every attempt of them, since GitHub
 * keeps them all. GitHub's API of checks itself is closed to a token for one repository only.
 */
class GitHubCheckResults {

    private static final ParameterizedTypeReference<WorkflowRuns> RUNS = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<WorkflowJobs> JOBS = new ParameterizedTypeReference<>() {
    };
    private static final String PULL_REQUEST_EVENT = "pull_request";
    private static final String SUCCESS = "success";

    private final GitHubReader github;

    GitHubCheckResults(GitHubReader github) {
        this.github = github;
    }

    /** Asked for without a filter: GitHub cuts a filtered list off after 1000 runs. */
    PullRequestRuns pullRequestRuns() {
        List<WorkflowRuns> pages = github.pages(RUNS, "/actions/runs");
        Map<Long, WorkflowRun> runs = pages.stream().flatMap(page -> page.workflowRuns().stream())
                .collect(Collectors.toMap(WorkflowRun::id, run -> run, (one, same) -> one));
        if (runs.size() < pages.getFirst().totalCount()) {
            throw new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER);
        }
        return new PullRequestRuns(runs.values().stream().filter(run -> PULL_REQUEST_EVENT.equals(run.event()))
                .collect(Collectors.groupingBy(WorkflowRun::headSha,
                        Collectors.mapping(WorkflowRun::id, Collectors.toSet()))));
    }

    List<CheckResult> on(String commitSha, PullRequestRuns runs) {
        return runs.idsByCommit().getOrDefault(commitSha, Set.of()).stream()
                .flatMap(run -> github.pages(JOBS, "/actions/runs/{run}/jobs?filter=all", run).stream())
                .flatMap(page -> page.jobs().stream())
                .filter(job -> job.completedAt() != null)
                .map(GitHubCheckResults::toDomain).toList();
    }

    private static CheckResult toDomain(WorkflowJob job) {
        return new CheckResult(job.name(), SUCCESS.equals(job.conclusion()), job.completedAt());
    }

    /** The ids of the runs for pull requests, by the commit they ran on. */
    record PullRequestRuns(Map<String, Set<Long>> idsByCommit) {

        PullRequestRuns {
            idsByCommit = Map.copyOf(idsByCommit);
        }
    }
}
