package io.github.egeozdemirr.corebank.kafkasetup;

/** What was done about one kind of thing; after a second run nothing is created or changed. */
public record Summary(String kind, int created, int changed, int unchanged) {

    @Override
    public String toString() {
        return "%s: %d created, %d changed, %d unchanged".formatted(kind, created, changed, unchanged);
    }
}
