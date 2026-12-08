package io.github.egeozdemirr.corebank.account.application;

import java.util.List;
import java.util.function.Function;

public record PageResult<T>(List<T> items, int page, int size, long totalItems) {

    public PageResult {
        items = List.copyOf(items);
    }

    /** A page for a requester who may see nothing: no items, and no hint of how many exist. */
    static <T> PageResult<T> empty(PageQuery pageQuery) {
        return new PageResult<>(List.of(), pageQuery.page(), pageQuery.size(), 0);
    }

    <R> PageResult<R> map(Function<T, R> mapper) {
        return new PageResult<>(items.stream().map(mapper).toList(), page, size, totalItems);
    }
}
