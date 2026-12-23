package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import io.github.egeozdemirr.corebank.aml.application.ReviewSample;
import java.security.SecureRandom;

/** Draws each dismissal on its own with a random number nobody can predict from the alert or from earlier draws. */
class RandomReviewSample implements ReviewSample {

    private final SecureRandom random = new SecureRandom();
    private final int percent;

    RandomReviewSample(int percent) {
        this.percent = percent;
    }

    @Override
    public boolean drawNext() {
        return random.nextInt(CaseworkProperties.ALL) < percent;
    }
}
