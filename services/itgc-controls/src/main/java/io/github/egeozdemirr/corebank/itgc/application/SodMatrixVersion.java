package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrix;
import java.time.Instant;

/** What is kept of a version of the matrix: its content as text, and when the service first ran with it. */
public record SodMatrixVersion(int version, String content, Instant registeredAt) {

    static SodMatrixVersion of(SodMatrix matrix, Instant registeredAt) {
        return new SodMatrixVersion(matrix.version(), matrix.canonicalText(), registeredAt);
    }
}
