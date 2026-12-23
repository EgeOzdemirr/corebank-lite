package io.github.egeozdemirr.corebank.aml.application;

/** Draws which dismissals a supervisor reviews (ADR-0032, K10). No analyst can tell the draw in advance. */
public interface ReviewSample {

    boolean drawNext();
}
