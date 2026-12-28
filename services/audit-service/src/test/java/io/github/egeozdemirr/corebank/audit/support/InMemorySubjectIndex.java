package io.github.egeozdemirr.corebank.audit.support;

import io.github.egeozdemirr.corebank.audit.application.port.IndexGenerations;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndex;
import io.github.egeozdemirr.corebank.audit.domain.subject.GenerationReason;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexDifference;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexEntry;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** In-memory fake of the subject index and its generations, with a key the test can change. */
public final class InMemorySubjectIndex implements SubjectIndex, IndexGenerations {

    private record Entry(Subject subject, long sequenceNumber) {
    }

    private static final String NOT_ALL_KNOWN = "not all known";

    private final TreeMap<Integer, IndexGeneration> inUse = new TreeMap<>();
    private final Map<Integer, String> keys = new HashMap<>();
    private final Map<Integer, Set<Entry>> entries = new HashMap<>();
    private final Map<Integer, Set<Long>> unindexed = new HashMap<>();
    private String key = "first key";
    private int started;

    @Override
    public void add(long sequenceNumber, RecordSubjects subjects) {
        inUse.values().stream().filter(generation -> keys.get(generation.number()).equals(key))
                .forEach(generation -> fill(generation, sequenceNumber, subjects));
    }

    @Override
    public void fill(IndexGeneration generation, long sequenceNumber, RecordSubjects subjects) {
        subjects.subjects().forEach(subject -> {
            if (!entries.get(generation.number()).add(new Entry(subject, sequenceNumber))) {
                throw new IllegalStateException("Indexed twice: " + sequenceNumber);
            }
        });
        subjects.incomplete().ifPresent(reason -> unindexed.get(generation.number()).add(sequenceNumber));
    }

    @Override
    public Set<IndexEntry> entriesFor(long sequenceNumber, RecordSubjects subjects) {
        Set<IndexEntry> expected = new HashSet<>();
        subjects.subjects().forEach(subject -> expected.add(new IndexEntry(sequenceNumber, subject.toString())));
        subjects.incomplete().ifPresent(reason -> expected.add(new IndexEntry(sequenceNumber, NOT_ALL_KNOWN)));
        return expected;
    }

    @Override
    public Set<IndexEntry> entries(IndexGeneration generation, long after, long upTo) {
        Set<IndexEntry> found = new HashSet<>();
        entries.get(generation.number()).forEach(entry ->
                found.add(new IndexEntry(entry.sequenceNumber(), entry.subject().toString())));
        unindexed.get(generation.number()).forEach(number -> found.add(new IndexEntry(number, NOT_ALL_KNOWN)));
        found.removeIf(entry -> entry.sequenceNumber() <= after || entry.sequenceNumber() > upTo);
        return found;
    }

    @Override
    public Optional<IndexGeneration> newest() {
        return inUse.isEmpty() ? Optional.empty() : Optional.of(withKey(inUse.lastEntry().getValue()));
    }

    @Override
    public Optional<IndexGeneration> active() {
        return inUse.values().stream().filter(IndexGeneration::active).map(this::withKey).findFirst();
    }

    @Override
    public Optional<IndexGeneration> holdActive() {
        return active();
    }

    @Override
    public IndexGeneration start(GenerationReason reason, IndexRequirements requirements, long backfillUpTo,
                                 Instant at) {
        inUse.values().removeIf(generation -> !generation.active() || !keys.get(generation.number()).equals(key));
        started++;
        keys.put(started, key);
        entries.put(started, new HashSet<>());
        unindexed.put(started, new HashSet<>());
        return put(new IndexGeneration(started, reason, requirements.rulesVersion(), true,
                requirements.rebuildRequest(), backfillUpTo, 0, false));
    }

    @Override
    public IndexGeneration filledUpTo(IndexGeneration generation, long sequenceNumber) {
        return put(new IndexGeneration(generation.number(), generation.reason(), generation.rulesVersion(),
                generation.currentKey(), generation.rebuildRequest(), generation.backfillUpTo(), sequenceNumber,
                false));
    }

    @Override
    public void activate(IndexGeneration generation, Instant at) {
        inUse.values().removeIf(IndexGeneration::active);
        put(new IndexGeneration(generation.number(), generation.reason(), generation.rulesVersion(),
                generation.currentKey(), generation.rebuildRequest(), generation.backfillUpTo(),
                generation.filledUpTo(), true));
    }

    @Override
    public IndexDifference difference(IndexGeneration generation, IndexGeneration before) {
        return new IndexDifference(onlyIn(generation, before), onlyIn(before, generation));
    }

    @Override
    public long unindexedRecords(IndexGeneration generation, long upTo) {
        return unindexed.get(generation.number()).stream().filter(number -> number <= upTo).count();
    }

    @Override
    public int removeRetired() {
        Set<Integer> retired = new HashSet<>(entries.keySet());
        retired.removeAll(inUse.keySet());
        int removed = retired.stream().mapToInt(number -> entries.get(number).size()).sum();
        retired.forEach(entries::remove);
        return removed;
    }

    /** The records the active generation finds for a subject, oldest first. */
    public Set<Long> recordsAbout(Subject subject) {
        Set<Long> found = new TreeSet<>();
        active().ifPresent(generation -> entries.get(generation.number()).stream()
                .filter(entry -> entry.subject().equals(subject)).map(Entry::sequenceNumber).forEach(found::add));
        return found;
    }

    /** Hides a record from every search, as an intruder would. */
    public void hide(Subject subject, long sequenceNumber) {
        entries.values().forEach(rows -> rows.remove(new Entry(subject, sequenceNumber)));
    }

    /** Claims that a record is about something, as an intruder could. */
    public void claim(Subject subject, long sequenceNumber) {
        entries.values().forEach(rows -> rows.add(new Entry(subject, sequenceNumber)));
    }

    public void changeKey(String newKey) {
        key = newKey;
    }

    public int generationsKept() {
        return entries.size();
    }

    private IndexGeneration put(IndexGeneration generation) {
        inUse.put(generation.number(), generation);
        return generation;
    }

    private long onlyIn(IndexGeneration generation, IndexGeneration other) {
        return entries.get(generation.number()).stream()
                .filter(entry -> !entries.get(other.number()).contains(entry)).count();
    }

    private IndexGeneration withKey(IndexGeneration generation) {
        return new IndexGeneration(generation.number(), generation.reason(), generation.rulesVersion(),
                keys.get(generation.number()).equals(key), generation.rebuildRequest(), generation.backfillUpTo(),
                generation.filledUpTo(), generation.active());
    }
}
