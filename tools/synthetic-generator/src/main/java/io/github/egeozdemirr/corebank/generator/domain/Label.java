package io.github.egeozdemirr.corebank.generator.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Says which events form a pattern. Labels are written apart from the events and never into one: the schemas refuse
 * unknown properties, and a consumer must not be able to tell a labelled event from any other (ADR-0028).
 *
 * @param subject the account whose behaviour forms the pattern
 * @param eventIds the events that form it, in the order they occurred
 */
public record Label(UUID labelId, SuspiciousPattern pattern, Expectation expectation, AccountId subject,
                    List<EventId> eventIds, Instant from, Instant until) {

    public Label {
        Objects.requireNonNull(labelId, "labelId");
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(expectation, "expectation");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(until, "until");
        eventIds = List.copyOf(eventIds);
        if (eventIds.isEmpty() || until.isBefore(from)) {
            throw new IllegalArgumentException("A label names at least one event, from the first to the last");
        }
    }
}
