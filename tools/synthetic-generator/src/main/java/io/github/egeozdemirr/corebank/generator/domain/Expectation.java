package io.github.egeozdemirr.corebank.generator.domain;

/** What a labelled pattern should lead to. */
public enum Expectation {
    /** The pattern itself: its rule should raise an alert. */
    SUSPICIOUS,
    /**
     * Close to the pattern but outside it on purpose (spread over a longer time, a shorter quiet period): its rule
     * should stay silent. Near misses keep the evaluation from rewarding a rule that alerts on everything.
     */
    NEAR_MISS
}
