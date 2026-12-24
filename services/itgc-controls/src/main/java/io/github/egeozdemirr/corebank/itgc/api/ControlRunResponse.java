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
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A run with its findings, its sample and what its report shows in full. The population's digest and the sample's seed
 * let an auditor prove the population and draw the sample again; population and sample are {@code null} when the source
 * was unavailable.
 */
record ControlRunResponse(UUID id, String controlId, int controlVersion, String basis, ControlOutcome outcome,
                          UnavailableReason unavailableReason, TestedPopulation population, DrawnSample sample,
                          List<FoundBreach> findings, List<Line> evidence, Instant startedAt,
                          Instant finishedAt) {

    static ControlRunResponse from(ControlRun run) {
        return switch (run.result()) {
            case Concluded concluded -> response(run, null,
                    new TestedPopulation(concluded.populationSize(), concluded.populationSha256()),
                    DrawnSample.from(concluded.sample()),
                    concluded.findings().stream().map(FoundBreach::from).toList(),
                    concluded.evidence().stream().map(Line::from).toList());
            case SourceUnavailable unavailable -> response(run, unavailable.reason(), null, null, List.of(), List.of());
        };
    }

    private static ControlRunResponse response(ControlRun run, UnavailableReason reason, TestedPopulation population,
                                               DrawnSample sample, List<FoundBreach> findings,
                                               List<Line> evidence) {
        return new ControlRunResponse(run.id(), run.control().id().value(), run.control().version(),
                run.control().basis(), run.outcome(), reason, population, sample, findings, evidence,
                run.startedAt(), run.finishedAt());
    }

    /** {@code sha256}: of the subject ids in ascending order, one per line. */
    record TestedPopulation(int size, String sha256) {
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

    record FoundBreach(String code, String subjectId, String subjectName, String matter) {

        static FoundBreach from(Finding finding) {
            return new FoundBreach(finding.code(), finding.subject().id(), finding.subject().name(),
                    finding.matter());
        }
    }
}
