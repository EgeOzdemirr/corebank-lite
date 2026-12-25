package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** A finding the run made whose risk its owner accepted beforehand. It stays a finding, named with the acceptance. */
public record AcceptedFinding(Finding finding, String acceptanceId) {

    public AcceptedFinding {
        Objects.requireNonNull(finding, "finding");
        Objects.requireNonNull(acceptanceId, "acceptanceId");
    }

    /** Refuses the acceptance of something that is not among the findings. */
    static void requireAmong(List<Finding> findings, List<AcceptedFinding> accepted) {
        if (!findings.containsAll(accepted.stream().map(AcceptedFinding::finding).toList())) {
            throw new IllegalArgumentException("only what the run found can be accepted");
        }
    }

    static Optional<String> idOfAcceptance(Finding finding, List<AcceptedFinding> accepted) {
        return accepted.stream().filter(covered -> covered.finding().equals(finding))
                .map(AcceptedFinding::acceptanceId).findFirst();
    }
}
