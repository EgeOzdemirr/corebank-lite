package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.List;

/**
 * What a control's tests saw and found: every item of the population, not a selection, the breaches, the tests the
 * source could not answer, and what the report must show in full.
 */
public record Examination(Population population, List<Finding> findings, List<UnavailableTest> unavailableTests,
                          List<EvidenceLine> evidence) {

    public Examination {
        findings = List.copyOf(findings);
        unavailableTests = List.copyOf(unavailableTests);
        evidence = List.copyOf(evidence);
    }

    /** For a control whose source answers all of its tests or none. */
    public Examination(Population population, List<Finding> findings, List<EvidenceLine> evidence) {
        this(population, findings, List.of(), evidence);
    }

    /** For a control whose report needs no more than its findings and sample, too. */
    public Examination(Population population, List<Finding> findings) {
        this(population, findings, List.of());
    }
}
