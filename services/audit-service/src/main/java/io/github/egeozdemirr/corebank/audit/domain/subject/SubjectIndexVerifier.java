package io.github.egeozdemirr.corebank.audit.domain.subject;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Compares the subject index with the chain, a page of records at a time, so neither has to fit in memory. */
public final class SubjectIndexVerifier {

    private static final Comparator<IndexEntry> IN_CHAIN_ORDER =
            Comparator.comparingLong(IndexEntry::sequenceNumber).thenComparing(IndexEntry::content);

    private final int generation;
    private final Map<Integer, Long> erased = new HashMap<>();
    private final Set<Long> unreadableOnPage = new HashSet<>();
    private final Set<IndexEntry> expectedOnPage = new HashSet<>();
    private long checkedRecords;
    private Deviation missing = Deviation.NONE;
    private Deviation unfounded = Deviation.NONE;
    private Deviation unreadable = Deviation.NONE;

    public SubjectIndexVerifier(int generation) {
        this.generation = generation;
    }

    /** A record that was read, with the entries the index must have for it. */
    public void readable(Set<IndexEntry> expected) {
        checkedRecords++;
        expectedOnPage.addAll(expected);
    }

    /** A record nobody can read, for a reason nobody recorded. */
    public void unreadable(long sequenceNumber) {
        checkedRecords++;
        unreadable = unreadable.andAt(sequenceNumber);
        unreadableOnPage.add(sequenceNumber);
    }

    /** A record that cannot be read any more because this key was destroyed, which is on record. */
    public void erased(long sequenceNumber, int keyId) {
        checkedRecords++;
        erased.merge(keyId, 1L, Long::sum);
        unreadableOnPage.add(sequenceNumber);
    }

    /** Ends a page: {@code actual} is everything the index holds between the page before and this one's end. */
    public void endPage(Set<IndexEntry> actual) {
        Set<IndexEntry> absent = inChainOrder(expectedOnPage);
        absent.removeAll(actual);
        Set<IndexEntry> extra = inChainOrder(actual);
        extra.removeAll(expectedOnPage);
        extra.removeIf(entry -> unreadableOnPage.contains(entry.sequenceNumber()));
        absent.forEach(entry -> missing = missing.andAt(entry.sequenceNumber()));
        extra.forEach(entry -> unfounded = unfounded.andAt(entry.sequenceNumber()));
        expectedOnPage.clear();
        unreadableOnPage.clear();
    }

    public SubjectIndexVerification finish() {
        return new SubjectIndexVerification(generation, checkedRecords, missing, unfounded, unreadable, erased);
    }

    private static Set<IndexEntry> inChainOrder(Set<IndexEntry> entries) {
        Set<IndexEntry> sorted = new TreeSet<>(IN_CHAIN_ORDER);
        sorted.addAll(entries);
        return sorted;
    }
}
