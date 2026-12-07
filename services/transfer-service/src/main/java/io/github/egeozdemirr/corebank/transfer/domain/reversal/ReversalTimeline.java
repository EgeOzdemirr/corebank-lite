package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * When each step of a reversal happened; steps that did not happen (yet) are empty.
 *
 * @param requestedAt when the reverser asked for it
 * @param approvedAt  when a checker approved it
 * @param postedAt    when the compensating posting was recorded
 * @param rejectedAt  when a checker or the ledger rejected it
 */
public record ReversalTimeline(Instant requestedAt, Instant approvedAt, Instant postedAt, Instant rejectedAt) {

    public ReversalTimeline {
        Objects.requireNonNull(requestedAt, "requestedAt");
    }

    public static ReversalTimeline requestedAt(Instant requestedAt) {
        return new ReversalTimeline(requestedAt, null, null, null);
    }

    ReversalTimeline approved(Instant at) {
        return new ReversalTimeline(requestedAt, Objects.requireNonNull(at, "at"), postedAt, rejectedAt);
    }

    ReversalTimeline posted(Instant at) {
        return new ReversalTimeline(requestedAt, approvedAt, Objects.requireNonNull(at, "at"), rejectedAt);
    }

    ReversalTimeline rejected(Instant at) {
        return new ReversalTimeline(requestedAt, approvedAt, postedAt, Objects.requireNonNull(at, "at"));
    }

    public Optional<Instant> approved() {
        return Optional.ofNullable(approvedAt);
    }

    public Optional<Instant> posted() {
        return Optional.ofNullable(postedAt);
    }

    public Optional<Instant> rejected() {
        return Optional.ofNullable(rejectedAt);
    }
}
