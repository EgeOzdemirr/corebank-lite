package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.infrastructure.detection.LabelledTraffic.Delivery;
import io.github.egeozdemirr.corebank.aml.infrastructure.detection.LabelledTraffic.Detected;
import io.github.egeozdemirr.corebank.aml.infrastructure.detection.LabelledTraffic.RaisedAlert;
import io.github.egeozdemirr.corebank.generator.domain.Expectation;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.GenerationSettings;
import io.github.egeozdemirr.corebank.generator.domain.Label;
import io.github.egeozdemirr.corebank.generator.domain.SuspiciousPattern;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Precision and recall of every rule in force on labelled synthetic traffic (ADR-0028, decision K9; method and
 * limits in docs/aml-evaluation.md). The traffic follows the generator's own settings with seeds of the evaluation's
 * own, never the generator's default one, which the rules were developed against; besides the patterns it holds
 * their near misses and normal traffic. On every seed each rule finds at least {@link #MINIMUM_RECALL} of its
 * patterns, and at least {@link #MINIMUM_PRECISION} of its true and false positives are right; alerts triggered only by
 * other labelled patterns' events are neither, and R05's name matches are judged once per account and listed entry
 * ({@link RuleScore}). The traffic also holds known blind
 * spots, suspicious behaviour a rule does not cover by design; they are reported, not held to a bound. The same
 * traffic delivered with every account's opening after the account's first transfer must raise the same alerts.
 */
class LabelledEvaluationTest {

    /** The first is the seed of the document's table for one run. */
    private static final List<Long> SEEDS = List.of(918_273_645L, 271_828_182L, 314_159_265L, 577_215_664L,
            141_421_356L);
    private static final BigDecimal MINIMUM_RECALL = new BigDecimal("0.90");
    private static final BigDecimal MINIMUM_PRECISION = new BigDecimal("0.80");
    private static final int RULES_IN_FORCE = 6;
    /** The synthetic person Mehmet Hacı Dörtyolkapı on the two shipped lists that name them. */
    private static final Set<String> ON_TWO_LISTS = Set.of("OFAC_SDN/90005", "EU_FSF/900004");
    private static final Path DOCUMENT = Path.of("../../docs/aml-evaluation.md");
    private static final String TABLE_HEAD = """
            | Rule | Patterns | Found | Alerts | Decisions | True positives | False positives | On near misses \
            | Beside other patterns | Pattern overlaps | Precision | Precision, earlier definition | Recall | F1 |
            | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
            """;

    @TempDir
    private static Path stateDirectory;

    private static final String BLIND_SPOT_TABLE_HEAD = """
            | Blind spot | Gets past | Instances | Alerted by that rule | Alerted by another rule | Other rules |
            | --- | --- | ---: | ---: | ---: | --- |
            """;

    private static final String NAME_MATCH_TABLE_HEAD = """
            | Seed | Alerts | Distinct matches | False matches | Alerts on false matches | Precision per match \
            | Share of alerts on listed parties |
            | --- | ---: | ---: | ---: | ---: | ---: | ---: |
            """;

    private static Map<Long, Evaluation> evaluationsBySeed;

    @BeforeAll
    static void evaluate() {
        RuleSet rules = LabelledTraffic.rulesInForce();
        evaluationsBySeed = SEEDS.stream()
                .collect(Collectors.toMap(Function.identity(), seed -> evaluate(rules, seed)));
    }

    static Stream<Long> seeds() {
        return SEEDS.stream();
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void everyRuleKeepsItsLowerBounds(long seed) {
        assertThat(evaluationsBySeed.get(seed).rules()).hasSize(RULES_IN_FORCE).allSatisfy(score -> {
            assertThat(score.patterns()).as("patterns of %s", score.ruleId()).isPositive();
            assertThat(score.recall()).as("recall of %s: %s", score.ruleId(), score)
                    .isGreaterThanOrEqualTo(MINIMUM_RECALL);
            assertThat(score.precision()).as("precision of %s: %s", score.ruleId(), score)
                    .isGreaterThanOrEqualTo(MINIMUM_PRECISION);
        });
    }

    /**
     * account-service's openings and transfer-service's transfers reach detection through two relays, so an opening
     * can arrive after the account's transfers (ADR-0028). Delivered that way, in the worst case for every account,
     * the traffic must raise exactly the alerts it raises as published, and the late openings must have raised some
     * of them: otherwise the run did not test the race.
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void lateOpenings_raiseTheSameAlerts(long seed) {
        Evaluation evaluation = evaluationsBySeed.get(seed);

        assertThat(evaluation.alertsWithLateOpenings()).isEqualTo(evaluation.alerts());
        assertThat(evaluation.lateOpeningAlerts()).isPositive();
    }

    /**
     * The score takes every match on a listed party's account as right, whichever entry it names. That holds only while
     * a name that matches several entries matches those of one person: the one both OFAC and the EU list.
     */
    @Test
    void aNameMatchesSeveralEntries_onlyIfTheyAreTheSamePerson() {
        List<Set<String>> severalEntries = evaluationsBySeed.values().stream()
                .flatMap(evaluation -> evaluation.alerts().stream()
                        .filter(alert -> alert.groupingKey().isPresent())
                        .collect(Collectors.groupingBy(RaisedAlert::accountId, Collectors.mapping(
                                LabelledEvaluationTest::listedEntry, Collectors.toSet())))
                        .values().stream())
                .filter(entries -> entries.size() > 1).toList();

        assertThat(severalEntries).isNotEmpty().containsOnly(ON_TWO_LISTS);
    }

    private static String listedEntry(RaisedAlert match) {
        return match.groupingKey().orElseThrow().substring(match.accountId().toString().length() + 1);
    }

    /** A change to a rule, its parameters or the traffic changes these tables, and the document with them. */
    @Test
    void theDocumentShowsTheseResults() throws IOException {
        List<RuleScore> totals = evaluationsBySeed.values().stream().map(Evaluation::rules)
                .flatMap(Collection::stream)
                .collect(Collectors.groupingBy(RuleScore::ruleId, Collectors.reducing(RuleScore::plus)))
                .values().stream().flatMap(Optional::stream)
                .sorted(Comparator.comparing(RuleScore::ruleId)).toList();
        List<BlindSpotScore> blindSpotTotals = evaluationsBySeed.values().stream().map(Evaluation::blindSpots)
                .flatMap(Collection::stream)
                .collect(Collectors.groupingBy(BlindSpotScore::blindSpot, Collectors.reducing(BlindSpotScore::plus)))
                .values().stream().flatMap(Optional::stream)
                .sorted(Comparator.comparing(BlindSpotScore::blindSpot)).toList();

        long warmUpAlerts = evaluationsBySeed.values().stream().mapToLong(Evaluation::warmUpAlerts).sum();

        assertThat(Files.readString(DOCUMENT, StandardCharsets.UTF_8))
                .contains(table(evaluationsBySeed.get(SEEDS.getFirst()).rules()))
                .contains(table(totals))
                .contains(nameMatchTable())
                .contains(blindSpotTable(blindSpotTotals))
                .contains("Alerts raised during the warm-up, on all five seeds together: **%d**.".formatted(
                        warmUpAlerts))
                .contains(("With every opening delivered after its account's first transfer, all five seeds raise the "
                        + "same alerts: **%d** openings arrived late, and **%d** alerts came only from evaluating "
                        + "transfers again after them.").formatted(
                        evaluationsBySeed.values().stream().mapToLong(Evaluation::lateOpenings).sum(),
                        evaluationsBySeed.values().stream().mapToLong(Evaluation::lateOpeningAlerts).sum()));
    }

    private static Evaluation evaluate(RuleSet rules, long seed) {
        GenerationSettings settings = LabelledTraffic.settings(seed);
        GeneratedTraffic traffic = LabelledTraffic.generate(settings);
        List<RaisedAlert> alerts = LabelledTraffic.detect(traffic, rules, stateDirectory.resolve(Long.toString(seed)));
        Detected late = LabelledTraffic.detect(traffic, rules, stateDirectory.resolve(seed + "-late-openings"),
                Delivery.OPENINGS_AFTER_FIRST_TRANSFER);
        return new Evaluation(rules.references().stream()
                .map(rule -> RuleScore.of(rule.ruleId().value(), traffic.labels(), alerts))
                .toList(),
                traffic.labels().stream().filter(label -> label.expectation() == Expectation.EXPECTED_MISS)
                        .map(Label::pattern).distinct()
                        .map(blindSpot -> BlindSpotScore.of(blindSpot, traffic.labels(), alerts)).toList(),
                alerts.stream().filter(alert -> alert.detectedAt().isBefore(settings.start())).count(),
                Set.copyOf(alerts), Set.copyOf(late.alerts()), late.lateOpenings(), late.lateOpeningAlerts());
    }

    /** R05's alerts beside its distinct matches: what an analyst receives and what the analyst decides. */
    private static String nameMatchTable() {
        return SEEDS.stream().map(seed -> {
            RuleScore score = evaluationsBySeed.get(seed).rules().stream()
                    .filter(rule -> rule.ruleId().equals(SanctionsScreeningParameters.RULE.value())).findFirst()
                    .orElseThrow();
            return "| `%d` | %d | %d | %d | %d | %s | %s |%n".formatted(seed, score.alerts(), score.decisions(),
                    score.falsePositives(), score.alertsOnFalsePositives(), score.precision(),
                    score.shareOfAlertsOnListedParties());
        }).collect(Collectors.joining("", NAME_MATCH_TABLE_HEAD, ""));
    }

    private static String blindSpotTable(List<BlindSpotScore> scores) {
        return scores.stream().map(score -> "| %s | %s | %d | %d | %d | %s |%n".formatted(
                        readable(score.blindSpot()), score.rule(), score.instances(), score.alertedByItsRule(),
                        score.alertedByAnotherRule(),
                        score.otherRules().isEmpty() ? "none" : String.join(", ", score.otherRules())))
                .collect(Collectors.joining("", BLIND_SPOT_TABLE_HEAD, ""));
    }

    /** STRUCTURING_ACROSS_ACCOUNTS as "Structuring across accounts". */
    private static String readable(SuspiciousPattern pattern) {
        String words = pattern.name().replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    /**
     * One seed's results: every rule's, every blind spot's, and how many alerts the warm-up before the period raised.
     * Those alerts are in the rules' counts like any other; the warm-up holds no labelled pattern, so each would be a
     * false positive on normal traffic. Then the alerts of the same traffic with every opening late, how many
     * openings were late and how many alerts only evaluating again after them raised.
     */
    private record Evaluation(List<RuleScore> rules, List<BlindSpotScore> blindSpots, long warmUpAlerts,
                              Set<RaisedAlert> alerts, Set<RaisedAlert> alertsWithLateOpenings, long lateOpenings,
                              long lateOpeningAlerts) {
    }

    private static String table(List<RuleScore> scores) {
        return scores.stream().map(score -> "| %s | %d | %d | %d | %d | %d | %d | %d | %d | %d | %s | %s | %s | %s |%n"
                        .formatted(score.ruleId(), score.patterns(), score.found(), score.alerts(),
                                score.decisions(), score.truePositives(), score.falsePositives(), score.onNearMisses(),
                                score.besideOtherPatterns(), score.patternOverlaps(), score.precision(),
                                score.precisionCountingOverlapsAsFalse(), score.recall(), score.f1()))
                .collect(Collectors.joining("", TABLE_HEAD, ""));
    }
}
