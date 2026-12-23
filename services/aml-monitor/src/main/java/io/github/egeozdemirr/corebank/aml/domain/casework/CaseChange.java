package io.github.egeozdemirr.corebank.aml.domain.casework;

import java.util.Objects;

/** A case after a step, with the step. */
public record CaseChange(AmlCase after, CaseStep step) {

    public CaseChange {
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(step, "step");
        if (after.version() != step.number()) {
            throw new IllegalArgumentException("a case's version is the number of its latest step");
        }
    }
}
