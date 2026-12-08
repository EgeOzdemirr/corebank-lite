package io.github.egeozdemirr.corebank.e2e.support;

/** The outcome of the panel's browser tests and everything they printed, for the assertion's message. */
public record BrowserTestRun(boolean passed, String output) {
}
