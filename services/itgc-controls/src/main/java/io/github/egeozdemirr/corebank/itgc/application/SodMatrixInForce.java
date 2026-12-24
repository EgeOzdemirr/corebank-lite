package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.sod.SodMatrix;
import java.time.Instant;

/** The matrix the controls run with, and since when its version is on record. */
public record SodMatrixInForce(SodMatrix matrix, Instant registeredAt) {
}
