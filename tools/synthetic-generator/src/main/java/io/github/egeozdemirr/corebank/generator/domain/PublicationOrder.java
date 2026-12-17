package io.github.egeozdemirr.corebank.generator.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Orders events the way P1's relays publish them: each account's events in the order they occurred, but every event
 * a little after it occurred, by up to {@code maximumLag}, so that the topics interleave out of order (handover, "The
 * event envelope"). Consumers must therefore work in event time, as aml-monitor does.
 */
public final class PublicationOrder {

    private final Duration maximumLag;
    private final Randomness randomness;

    public PublicationOrder(Duration maximumLag, Randomness randomness) {
        this.maximumLag = Settings.positive(maximumLag, "maximumPublicationLag");
        this.randomness = randomness;
    }

    /** The map of last publications is local to one call and never shared, so it needs no concurrent map. */
    @SuppressWarnings("PMD.UseConcurrentHashMap")
    public List<SyntheticEvent> order(List<SyntheticEvent> events) {
        List<SyntheticEvent> byOccurrence = events.stream()
                .sorted(Comparator.comparing(SyntheticEvent::occurredAt)).toList();
        Map<AccountId, Instant> lastPublication = new HashMap<>();
        List<Publication> publications = new ArrayList<>(byOccurrence.size());
        for (SyntheticEvent event : byOccurrence) {
            Instant publishedAt = event.occurredAt().plus(randomness.upTo(maximumLag));
            Instant previous = lastPublication.get(event.partitionKey());
            if (previous != null && publishedAt.isBefore(previous)) {
                publishedAt = previous;
            }
            lastPublication.put(event.partitionKey(), publishedAt);
            publications.add(new Publication(event, publishedAt, publications.size()));
        }
        return publications.stream()
                .sorted(Comparator.comparing(Publication::publishedAt).thenComparingInt(Publication::sequence))
                .map(Publication::event).toList();
    }

    /** The sequence keeps the occurrence order between events published at the same instant. */
    private record Publication(SyntheticEvent event, Instant publishedAt, int sequence) {
    }
}
