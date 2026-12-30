package io.github.egeozdemirr.corebank.itgc.domain.control;

/**
 * What a run's outcome is worth to a reader. The outcome alone does not say it: a control that had nothing to test and
 * one that could not reach its source are both without a verdict, and runs from before {@code NOTHING_TO_TEST} called
 * an empty population EFFECTIVE. Those runs stay as they were recorded and are marked wherever they are shown.
 */
public enum Conclusion {
    /** A verdict that rests on what was tested, or on a finding. */
    VERDICT,
    /** EFFECTIVE although nothing was tested: on record from before that was no verdict any more. */
    VERDICT_ON_NOTHING,
    /** The source was read whole and held nothing to test. */
    NOTHING_TO_TEST,
    /** The source, or one of its tests, gave no answer. */
    NO_ANSWER;

    /** @param unavailableReason {@code null} for a run with a verdict */
    public static Conclusion of(ControlOutcome outcome, UnavailableReason unavailableReason, int populationSize) {
        if (unavailableReason == UnavailableReason.NOTHING_TO_TEST) {
            return NOTHING_TO_TEST;
        }
        if (outcome == ControlOutcome.SOURCE_UNAVAILABLE) {
            return NO_ANSWER;
        }
        return outcome == ControlOutcome.EFFECTIVE && populationSize == 0 ? VERDICT_ON_NOTHING : VERDICT;
    }

    boolean isVerdict() {
        return this == VERDICT || this == VERDICT_ON_NOTHING;
    }
}
