package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.domain.subject.IndexDifference;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import java.util.Objects;
import java.util.Optional;

/**
 * A finished build of the subject index, as the chain records it.
 *
 * @param unindexedRecords how many records' subjects are not, or not all, known
 * @param difference       what the generation before had wrong; only for a rebuild with the same rules and key, since
 *                         otherwise the two are not comparable
 */
public record SubjectIndexBuild(IndexGeneration generation, long unindexedRecords,
                                Optional<IndexDifference> difference) {

    public SubjectIndexBuild {
        Objects.requireNonNull(generation, "generation");
        Objects.requireNonNull(difference, "difference");
    }
}
