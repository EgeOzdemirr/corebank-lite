package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.List;
import java.util.stream.Stream;

/**
 * What a control's tests saw and found: every item of the population, not a selection, the breaches, the tests the
 * source could not answer, and what the report must show in full.
 */
public record Examination(Population population, List<Finding> findings, List<AcceptedFinding> acceptedFindings,
                          List<UnavailableTest> unavailableTests, List<EvidenceLine> evidence) {

    public Examination {
        findings = List.copyOf(findings);
        acceptedFindings = List.copyOf(acceptedFindings);
        unavailableTests = List.copyOf(unavailableTests);
        evidence = List.copyOf(evidence);
    }

    /** For a control none of whose findings is an accepted risk. */
    public Examination(Population population, List<Finding> findings, List<UnavailableTest> unavailableTests,
                       List<EvidenceLine> evidence) {
        this(population, findings, List.of(), unavailableTests, evidence);
    }

    /** For a control whose source answers all of its tests or none. */
    public Examination(Population population, List<Finding> findings, List<EvidenceLine> evidence) {
        this(population, findings, List.of(), evidence);
    }

    /** For a control whose report needs no more than its findings and sample, too. */
    public Examination(Population population, List<Finding> findings) {
        this(population, findings, List.of());
    }

    /** The same examination with what a further test of the control found. */
    public Examination and(List<Finding> furtherFindings) {
        return new Examination(population, Stream.concat(findings.stream(), furtherFindings.stream()).toList(),
                acceptedFindings, unavailableTests, evidence);
    }

    /** The same examination with the findings whose risk is accepted. */
    public Examination accepting(List<AcceptedFinding> accepted) {
        return new Examination(population, findings, accepted, unavailableTests, evidence);
    }

    /** The same examination with further lines for its report. */
    public Examination withEvidence(List<EvidenceLine> furtherEvidence) {
        return new Examination(population, findings, acceptedFindings, unavailableTests,
                Stream.concat(evidence.stream(), furtherEvidence.stream()).toList());
    }
}
