package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Everything a control tested, by subject id. The digest lets an auditor who lists the source again prove that it is
 * the same population, without the service keeping the whole list.
 *
 * @param eventTimes when an item happened, for one that is an event; one without a time exists now
 */
public record Population(List<ExaminedItem> items, Map<Subject, Instant> eventTimes) {

    private static final Comparator<ExaminedItem> BY_SUBJECT = Comparator.comparing(item -> item.subject().id());

    public Population {
        items = List.copyOf(items.stream().sorted(BY_SUBJECT).toList());
        if (new HashSet<>(items.stream().map(item -> item.subject().id()).toList()).size() != items.size()) {
            throw new IllegalArgumentException("the population holds a subject twice");
        }
        eventTimes = Map.copyOf(eventTimes);
    }

    /** For a control that tests what exists now. */
    public Population(List<ExaminedItem> items) {
        this(items, Map.of());
    }

    boolean isBefore(Subject subject, Instant start) {
        return Optional.ofNullable(eventTimes.get(subject)).filter(time -> time.isBefore(start)).isPresent();
    }

    /** What happened since then, and everything that exists now. */
    Population since(Instant start) {
        return new Population(items.stream().filter(item -> !isBefore(item.subject(), start)).toList(), eventTimes);
    }

    public int size() {
        return items.size();
    }

    /** SHA-256 of the subject ids in ascending order, one per line. */
    public String sha256() {
        return Sha256.hex(items.stream().map(item -> item.subject().id()).collect(Collectors.joining("\n")));
    }
}
