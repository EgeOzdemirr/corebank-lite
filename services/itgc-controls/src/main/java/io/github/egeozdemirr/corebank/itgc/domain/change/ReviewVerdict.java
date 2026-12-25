package io.github.egeozdemirr.corebank.itgc.domain.change;

/** What a review on a pull request says about the change. */
public enum ReviewVerdict {
    APPROVED,
    /** Asks for changes, or was an approval somebody withdrew. */
    NOT_APPROVED,
    /** Comments only; the reviewer's earlier verdict stands. */
    NONE
}
