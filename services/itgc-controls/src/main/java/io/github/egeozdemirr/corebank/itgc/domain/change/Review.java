package io.github.egeozdemirr.corebank.itgc.domain.change;

import java.time.Instant;
import java.util.Objects;

/** One review: whose, what it says, and which commit of the pull request it was given for. */
public record Review(String reviewer, ReviewVerdict verdict, String commitSha, Instant submittedAt) {

    public Review {
        Objects.requireNonNull(reviewer, "reviewer");
        Objects.requireNonNull(verdict, "verdict");
        Objects.requireNonNull(commitSha, "commitSha");
        Objects.requireNonNull(submittedAt, "submittedAt");
    }
}
