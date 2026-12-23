package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.Objects;

/** A supervisor's verdict on a sampled dismissal. */
public record DismissalReview(ReviewVerdict verdict, StaffAction reviewed) {

    public DismissalReview {
        Objects.requireNonNull(verdict, "verdict");
        Objects.requireNonNull(reviewed, "reviewed");
    }
}
