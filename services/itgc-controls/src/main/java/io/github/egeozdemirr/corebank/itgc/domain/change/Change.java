package io.github.egeozdemirr.corebank.itgc.domain.change;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One commit on the protected branch and the pull request that made it.
 *
 * @param pullRequest empty if the commit reached the branch without one
 */
public record Change(String sha, String author, Instant committedAt, Optional<MergedPullRequest> pullRequest) {

    public Change {
        Objects.requireNonNull(sha, "sha");
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(committedAt, "committedAt");
        Objects.requireNonNull(pullRequest, "pullRequest");
    }
}
