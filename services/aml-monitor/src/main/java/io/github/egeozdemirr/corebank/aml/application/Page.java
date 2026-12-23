package io.github.egeozdemirr.corebank.aml.application;

import java.util.List;

/** One page of a list and how many items the whole list has. */
public record Page<T>(List<T> items, PageQuery query, long totalItems) {

    public Page {
        items = List.copyOf(items);
    }
}
