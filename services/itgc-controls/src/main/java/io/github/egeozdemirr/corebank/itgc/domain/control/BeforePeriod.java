package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.List;
import java.util.Optional;

/** What a run tested and found from before its audit period: shown in full, and no part of the verdict. */
public record BeforePeriod(int populationSize, List<Finding> findings, List<AcceptedFinding> acceptedFindings) {

    public static final BeforePeriod NOTHING = new BeforePeriod(0, List.of(), List.of());

    public BeforePeriod {
        findings = List.copyOf(findings);
        acceptedFindings = List.copyOf(acceptedFindings);
        AcceptedFinding.requireAmong(findings, acceptedFindings);
    }

    /** The acceptance that covers the finding; empty while it is open. */
    public Optional<String> acceptanceOf(Finding finding) {
        return AcceptedFinding.idOfAcceptance(finding, acceptedFindings);
    }
}
