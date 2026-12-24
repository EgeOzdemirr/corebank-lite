package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.List;

/** What a control's test saw and found: every item of the population, not a selection. */
public record Examination(Population population, List<Finding> findings) {

    public Examination {
        findings = List.copyOf(findings);
    }
}
