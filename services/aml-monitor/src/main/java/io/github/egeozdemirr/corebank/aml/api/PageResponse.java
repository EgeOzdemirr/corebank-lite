package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.Page;
import java.util.List;
import java.util.function.Function;

/** One page of a list. */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems) {

    public PageResponse {
        items = List.copyOf(items);
    }

    static <S, T> PageResponse<T> from(Page<S> result, Function<S, T> toResponse) {
        return new PageResponse<>(result.items().stream().map(toResponse).toList(), result.query().page(),
                result.query().size(), result.totalItems());
    }
}
