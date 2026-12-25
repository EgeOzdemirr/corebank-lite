package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.retention.Deletion;
import java.util.List;

/** This service's record of everything the monitoring says it deleted, append-only. */
public interface Deletions {

    /** Adds it, unless the same event is on record. */
    void add(Deletion deletion);

    List<Deletion> all();
}
