package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Instant;

/** When a control ran, and what its outcome is worth. */
public record RunSpan(Instant startedAt, Instant finishedAt, Conclusion conclusion) {
}
