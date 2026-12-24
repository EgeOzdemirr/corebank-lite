package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.List;

/**
 * What a control's test saw and found: every item of the population, not a selection, the breaches, and what its report
 * must show in full.
 */
public record Examination(Population population, List<Finding> findings, List<EvidenceLine> evidence) {

    public Examination {
        findings = List.copyOf(findings);
        evidence = List.copyOf(evidence);
    }

    /** For a control whose report needs no more than its findings and sample. */
    public Examination(Population population, List<Finding> findings) {
        this(population, findings, List.of());
    }
}
