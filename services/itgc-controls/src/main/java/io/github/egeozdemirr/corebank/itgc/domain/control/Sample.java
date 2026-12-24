package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The items an auditor tests again by hand. The test itself covers the whole population; the sample is drawn so that
 * nobody chooses it and anybody can draw it again: the items whose SHA-256 of "seed:subject id" is lowest.
 */
public record Sample(String seed, List<ExaminedItem> items) {

    public Sample {
        Objects.requireNonNull(seed, "seed");
        items = List.copyOf(items);
    }

    public static Sample draw(Population population, String seed, int size) {
        if (size <= 0) {
            throw new IllegalArgumentException("a sample has at least one item: " + size);
        }
        return new Sample(seed, population.items().stream()
                .sorted(Comparator.comparing((ExaminedItem item) -> Sha256.hex(seed + ":" + item.subject().id())))
                .limit(size)
                .toList());
    }
}
