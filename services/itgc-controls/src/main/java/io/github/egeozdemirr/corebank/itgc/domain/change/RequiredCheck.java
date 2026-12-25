package io.github.egeozdemirr.corebank.itgc.domain.change;

import java.time.Instant;
import java.util.Objects;

/** A check every change must have passed, and since when: no earlier change could wait for it. */
public record RequiredCheck(String name, Instant requiredFrom) {

    public RequiredCheck {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(requiredFrom, "requiredFrom");
        if (name.isBlank()) {
            throw new IllegalArgumentException("a required check needs a name");
        }
    }

    boolean appliesTo(MergedPullRequest pullRequest) {
        return !pullRequest.mergedAt().isBefore(requiredFrom);
    }
}
