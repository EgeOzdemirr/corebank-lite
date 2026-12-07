package io.github.egeozdemirr.corebank.transfer.application;

import java.util.List;

/** One page of a list, newest first, and how many items the whole list has. */
public record PageResult<T>(List<T> items, int page, int size, long totalItems) {

    public PageResult {
        items = List.copyOf(items);
    }

    static <T> PageResult<T> empty(PageQuery query) {
        return new PageResult<>(List.of(), query.page(), query.size(), 0);
    }
}
