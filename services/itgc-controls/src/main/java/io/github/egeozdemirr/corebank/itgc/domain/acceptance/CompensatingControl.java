package io.github.egeozdemirr.corebank.itgc.domain.acceptance;

/** What makes an accepted risk bearable. */
public enum CompensatingControl {
    /** Every check the branch required was green on the merged commit. */
    REQUIRED_CI_CHECKS(true),
    /** The quality gate was green on the merged commit. */
    SONARCLOUD_QUALITY_GATE(true),
    /** The change was reviewed with an AI and approved by the owner. Declared: no system can show that it happened. */
    AI_REVIEW_OWNER_APPROVAL(false);

    private final boolean verified;

    CompensatingControl(boolean verified) {
        this.verified = verified;
    }

    /** Whether each run tests it for each finding; the others are the owner's word. */
    public boolean isVerified() {
        return verified;
    }
}
