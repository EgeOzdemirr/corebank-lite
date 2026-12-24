package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/** One item of a control's population with the facts the test looked at, sorted by their name. */
public record ExaminedItem(Subject subject, SortedMap<String, String> facts) {

    public ExaminedItem {
        Objects.requireNonNull(subject, "subject");
        facts = Collections.unmodifiableSortedMap(new TreeMap<>(facts));
    }

    public ExaminedItem(Subject subject, Map<String, String> facts) {
        this(subject, new TreeMap<>(facts));
    }
}
