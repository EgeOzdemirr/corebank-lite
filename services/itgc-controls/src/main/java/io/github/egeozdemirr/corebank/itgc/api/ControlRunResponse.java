package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.SourceUnavailable;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Sample;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A run with its findings, its sample and what its report shows in full. The population's digest and the sample's seed
 * let an auditor prove the population and draw the sample again; population and sample are {@code null} when the source
 * could not be read at all, which {@code unavailableReason} explains.
 */
record ControlRunResponse(UUID id, String controlId, int controlVersion, String basis, ControlOutcome outcome,
                          UnavailableReason unavailableReason, TestedPopulation population, DrawnSample sample,
                          List<FoundBreach> findings, List<TestWithoutAnswer> unavailableTests,
                          List<Line> evidence, Instant startedAt,
                          Instant finishedAt) {

    static ControlRunResponse from(ControlRun run) {
        return switch (run.result()) {
            case Concluded concluded -> response(run, TestedPopulation.from(concluded),
                    DrawnSample.from(concluded.sample()), Breaches.from(concluded),
                    concluded.evidence().stream().map(Line::from).toList());
            case SourceUnavailable withoutSource -> response(run, null, null, Breaches.NONE, List.of());
        };
    }

    private static ControlRunResponse response(ControlRun run, TestedPopulation population, DrawnSample sample,
                                               Breaches breaches, List<Line> evidence) {
        return new ControlRunResponse(run.id(), run.control().id().value(), run.control().version(),
                run.control().basis(), run.outcome(), run.result().unavailableReason().orElse(null), population,
                sample, breaches.findings(), breaches.unavailableTests(), evidence, run.startedAt(),
                run.finishedAt());
    }

    /** What the tests said: the breaches, and the tests without an answer. */
    private record Breaches(List<FoundBreach> findings, List<TestWithoutAnswer> unavailableTests) {

        private static final Breaches NONE = new Breaches(List.of(), List.of());

        static Breaches from(Concluded concluded) {
            return new Breaches(concluded.findings().stream()
                    .map(finding -> FoundBreach.from(finding, concluded.acceptanceOf(finding).orElse(null))).toList(),
                    concluded.unavailableTests().stream().map(TestWithoutAnswer::from).toList());
        }
    }

    /** A test the source could not answer, by the code of the findings it makes. */
    record TestWithoutAnswer(String test, UnavailableReason reason) {

        static TestWithoutAnswer from(UnavailableTest unavailable) {
            return new TestWithoutAnswer(unavailable.test(), unavailable.reason());
        }
    }

    /** {@code sha256}: of the subject ids in ascending order, one per line. */
    record TestedPopulation(int size, String sha256) {

        static TestedPopulation from(Concluded concluded) {
            return new TestedPopulation(concluded.populationSize(), concluded.populationSha256());
        }
    }

    /** The items whose SHA-256 of "seed:subject id" is lowest. */
    record DrawnSample(String seed, List<Item> items) {

        static DrawnSample from(Sample sample) {
            return new DrawnSample(sample.seed(), sample.items().stream().map(Item::from).toList());
        }
    }

    record Item(String subjectId, String subjectName, Map<String, String> facts) {

        static Item from(ExaminedItem item) {
            return new Item(item.subject().id(), item.subject().name(), item.facts());
        }
    }

    /** A line of the report table its kind names, such as PRIVILEGED_ACCOUNT. */
    record Line(String kind, String subjectId, String subjectName, Map<String, String> facts) {

        static Line from(EvidenceLine line) {
            return new Line(line.kind(), line.item().subject().id(), line.item().subject().name(),
                    line.item().facts());
        }
    }

    /** {@code riskAcceptanceId}: the acceptance that covered it when the control ran, or {@code null}. */
    record FoundBreach(String code, String subjectId, String subjectName, String matter, String riskAcceptanceId) {

        static FoundBreach from(Finding finding, String riskAcceptanceId) {
            return new FoundBreach(finding.code(), finding.subject().id(), finding.subject().name(),
                    finding.matter(), riskAcceptanceId);
        }
    }
}
