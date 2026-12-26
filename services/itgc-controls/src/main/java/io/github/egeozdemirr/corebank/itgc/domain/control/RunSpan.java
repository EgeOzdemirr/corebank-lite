package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Instant;

/**
 * When a control ran, and whether it came to a verdict: a run without its source, or without one of its tests, did not.
 */
public record RunSpan(Instant startedAt, Instant finishedAt, boolean verdict) {
}
