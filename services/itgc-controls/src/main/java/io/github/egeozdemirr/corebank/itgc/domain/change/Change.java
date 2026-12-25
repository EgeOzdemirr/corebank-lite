package io.github.egeozdemirr.corebank.itgc.domain.change;

import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One commit on the protected branch and the pull request that made it.
 *
 * @param pullRequest empty if the commit reached the branch without one
 */
public record Change(String sha, String author, Instant committedAt, Optional<MergedPullRequest> pullRequest) {

    private static final int SHORT_SHA_LENGTH = 8;

    public Change {
        Objects.requireNonNull(sha, "sha");
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(committedAt, "committedAt");
        Objects.requireNonNull(pullRequest, "pullRequest");
    }

    /** The commit, by the pull request's number if one made it. */
    public Subject subject() {
        return new Subject(sha, pullRequest.map(made -> "#" + made.number())
                .orElseGet(() -> sha.substring(0, Math.min(SHORT_SHA_LENGTH, sha.length()))));
    }
}
