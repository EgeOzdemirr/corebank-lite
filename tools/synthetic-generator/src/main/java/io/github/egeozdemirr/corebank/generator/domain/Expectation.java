package io.github.egeozdemirr.corebank.generator.domain;

/** What a labelled pattern should lead to. */
public enum Expectation {
    /** The pattern itself: its rule should raise an alert. */
    SUSPICIOUS,
    /**
     * Close to the pattern but innocent (one transfer fewer, a smaller share passed on, a shorter quiet period): its
     * rule should stay silent. Near misses keep the evaluation from rewarding a rule that alerts on everything.
     */
    NEAR_MISS,
    /**
     * Suspicious, but outside what its rule covers by design: a known blind spot. Its rule is expected to stay silent;
     * whether another rule alerts shows how far the rules cover for each other. Not part of a rule's precision and
     * recall.
     */
    EXPECTED_MISS
}
