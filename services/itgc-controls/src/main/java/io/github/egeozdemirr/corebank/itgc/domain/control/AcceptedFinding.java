package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Objects;

/** A finding the run made whose risk its owner accepted beforehand. It stays a finding, named with the acceptance. */
public record AcceptedFinding(Finding finding, String acceptanceId) {

    public AcceptedFinding {
        Objects.requireNonNull(finding, "finding");
        Objects.requireNonNull(acceptanceId, "acceptanceId");
    }
}
