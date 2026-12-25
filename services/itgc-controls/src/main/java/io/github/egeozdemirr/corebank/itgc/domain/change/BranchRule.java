package io.github.egeozdemirr.corebank.itgc.domain.change;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/** A rule in force on the protected branch, such as pull_request, with its settings as the source words them. */
public record BranchRule(String type, SortedMap<String, String> settings) {

    public BranchRule {
        Objects.requireNonNull(type, "type");
        settings = Collections.unmodifiableSortedMap(new TreeMap<>(settings));
    }

    public BranchRule(String type, Map<String, String> settings) {
        this(type, new TreeMap<>(settings));
    }
}
