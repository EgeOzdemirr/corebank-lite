package io.github.egeozdemirr.corebank.generator.domain;

import java.util.List;

/**
 * What a run produced.
 *
 * @param events in the order they are published: each account's events in the order they occurred, the topics
 *               interleaved out of order as P1's relays interleave them
 * @param labels the patterns among them
 */
public record GeneratedTraffic(List<SyntheticEvent> events, List<Label> labels) {

    public GeneratedTraffic {
        events = List.copyOf(events);
        labels = List.copyOf(labels);
    }
}
