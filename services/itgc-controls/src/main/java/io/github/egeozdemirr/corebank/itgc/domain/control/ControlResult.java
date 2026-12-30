package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** How a run ended: with a verdict on the whole population, or without its source. */
public sealed interface ControlResult {

    ControlOutcome outcome();

    /** Why there is no verdict; empty if there is one. */
    Optional<UnavailableReason> unavailableReason();

    /** How many items were tested; none without the source. */
    int testedItems();

    /**
     * The control read its source. The outcome follows from the findings and, without any, from whether every test had
     * its answer: what could not be tested is never clean. An accepted finding is a finding like any other here; one
     * from before the audit period is none of them.
     */
    record Concluded(int populationSize, String populationSha256, Sample sample, List<Finding> findings,
                     List<AcceptedFinding> acceptedFindings, List<UnavailableTest> unavailableTests,
                     List<EvidenceLine> evidence, BeforePeriod beforePeriod)
            implements ControlResult {

        public Concluded {
            Objects.requireNonNull(populationSha256, "populationSha256");
            Objects.requireNonNull(sample, "sample");
            findings = List.copyOf(findings);
            acceptedFindings = List.copyOf(acceptedFindings);
            AcceptedFinding.requireAmong(findings, acceptedFindings);
            unavailableTests = List.copyOf(unavailableTests);
            evidence = List.copyOf(evidence);
            Objects.requireNonNull(beforePeriod, "beforePeriod");
        }

        /** The acceptance that covers the finding; empty while it is open. */
        public Optional<String> acceptanceOf(Finding finding) {
            return AcceptedFinding.idOfAcceptance(finding, acceptedFindings);
        }

        @Override
        public ControlOutcome outcome() {
            if (!findings.isEmpty()) {
                return ControlOutcome.NOT_EFFECTIVE;
            }
            return unavailableTests.isEmpty() ? ControlOutcome.EFFECTIVE : ControlOutcome.SOURCE_UNAVAILABLE;
        }

        @Override
        public int testedItems() {
            return populationSize;
        }

        /** The first test without an answer, unless another test's findings already are the verdict. */
        @Override
        public Optional<UnavailableReason> unavailableReason() {
            return findings.isEmpty()
                    ? unavailableTests.stream().map(UnavailableTest::reason).findFirst() : Optional.empty();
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

        @Override
        public Optional<UnavailableReason> unavailableReason() {
            return Optional.of(reason);
        }

        @Override
        public int testedItems() {
            return 0;
        }
    }
}
