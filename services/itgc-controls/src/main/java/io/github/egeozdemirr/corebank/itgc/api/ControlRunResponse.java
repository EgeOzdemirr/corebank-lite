package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.domain.control.BeforePeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.Conclusion;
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
 * could not be read at all, which {@code unavailableReason} explains. The outcome, the population, the sample and the
 * findings are the audit period's; what happened before it stands apart. {@code verdictOnEmptyPopulation} marks a run
 * that said EFFECTIVE although it had tested nothing, from before that was no verdict.
 */
record ControlRunResponse(UUID id, String controlId, int controlVersion, String basis, JudgedPeriod period,
                          ControlOutcome outcome, UnavailableReason unavailableReason,
                          boolean verdictOnEmptyPopulation,
                          TestedPopulation population, DrawnSample sample,
                          int findingCount, int acceptedFindingCount, List<FoundBreach> findings,
                          EarlierItems beforePeriod, List<TestWithoutAnswer> unavailableTests, List<Line> evidence,
                          Instant startedAt, Instant finishedAt) {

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
                run.control().basis(), JudgedPeriod.from(run.period().orElse(null)), run.outcome(),
                run.result().unavailableReason().orElse(null), run.conclusion() == Conclusion.VERDICT_ON_NOTHING,
                population,
                sample, breaches.findings().size(), breaches.acceptedFindingCount(), breaches.findings(),
                breaches.beforePeriod(), breaches.unavailableTests(), evidence, run.startedAt(),
                run.finishedAt());
    }

    /** What the tests said: the breaches, of the period and from before it, and the tests without an answer. */
    private record Breaches(List<FoundBreach> findings, int acceptedFindingCount, EarlierItems beforePeriod,
                            List<TestWithoutAnswer> unavailableTests) {

        private static final Breaches NONE = new Breaches(List.of(), 0, EarlierItems.from(BeforePeriod.NOTHING),
                List.of());

        static Breaches from(Concluded concluded) {
            return new Breaches(concluded.findings().stream()
                    .map(finding -> FoundBreach.from(finding, concluded.acceptanceOf(finding).orElse(null))).toList(),
                    concluded.acceptedFindings().size(), EarlierItems.from(concluded.beforePeriod()),
                    concluded.unavailableTests().stream().map(TestWithoutAnswer::from).toList());
        }
    }

    /** Before the period: tested and found all the same, and no part of the outcome. */
    record EarlierItems(int populationSize, int findingCount, int acceptedFindingCount,
                        List<FoundBreach> findings) {

        static EarlierItems from(BeforePeriod earlier) {
            return new EarlierItems(earlier.populationSize(), earlier.findings().size(),
                    earlier.acceptedFindings().size(), earlier.findings().stream()
                    .map(finding -> FoundBreach.from(finding, earlier.acceptanceOf(finding).orElse(null))).toList());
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
