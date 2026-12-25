package io.github.egeozdemirr.corebank.itgc.domain.review;

/** Where an access review stands; derived from its decisions, never stored. */
public enum ReviewStatus {
    OPEN,
    /** Every account is decided. */
    COMPLETED,
    /** A newer review replaced it before every account was decided. What was decided stands. */
    SUPERSEDED;

    public static ReviewStatus of(boolean allDecided, boolean superseded) {
        if (allDecided) {
            return COMPLETED;
        }
        return superseded ? SUPERSEDED : OPEN;
    }
}
