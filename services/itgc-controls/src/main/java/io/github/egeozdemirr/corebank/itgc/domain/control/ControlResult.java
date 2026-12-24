package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.List;
import java.util.Objects;

/** How a run ended: with a verdict on the whole population, or without its source. */
public sealed interface ControlResult {

    ControlOutcome outcome();

    /** The control read its source; the outcome follows from the findings and from nothing else. */
    record Concluded(int populationSize, String populationSha256, Sample sample, List<Finding> findings,
                     List<EvidenceLine> evidence)
            implements ControlResult {

        public Concluded {
            Objects.requireNonNull(populationSha256, "populationSha256");
            Objects.requireNonNull(sample, "sample");
            findings = List.copyOf(findings);
            evidence = List.copyOf(evidence);
        }

        @Override
        public ControlOutcome outcome() {
            return findings.isEmpty() ? ControlOutcome.EFFECTIVE : ControlOutcome.NOT_EFFECTIVE;
        }
    }

    record SourceUnavailable(UnavailableReason reason) implements ControlResult {

        public SourceUnavailable {
            Objects.requireNonNull(reason, "reason");
        }

        @Override
        public ControlOutcome outcome() {
            return ControlOutcome.SOURCE_UNAVAILABLE;
        }
    }
}
