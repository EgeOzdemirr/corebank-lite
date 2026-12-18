package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.infrastructure.detection.LabelledTraffic.RaisedAlert;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
 * patterns, and at least {@link #MINIMUM_PRECISION} of its alerts are right.
 */
class LabelledEvaluationTest {

    /** The first is the seed of the document's table for one run. */
    private static final List<Long> SEEDS = List.of(918_273_645L, 271_828_182L, 314_159_265L, 577_215_664L,
            141_421_356L);
    private static final BigDecimal MINIMUM_RECALL = new BigDecimal("0.90");
    private static final BigDecimal MINIMUM_PRECISION = new BigDecimal("0.80");
    private static final int RULES_IN_FORCE = 4;
    private static final Path DOCUMENT = Path.of("../../docs/aml-evaluation.md");
    private static final String TABLE_HEAD = """
            | Rule | Patterns | Found | Alerts | True positives | False positives | On near misses \
            | Beside other patterns | Precision | Recall | F1 |
            | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
            """;

    @TempDir
    private static Path stateDirectory;

    private static Map<Long, List<RuleScore>> scoresBySeed;

    @BeforeAll
    static void evaluate() {
        RuleSet rules = LabelledTraffic.rulesInForce();
        scoresBySeed = SEEDS.stream().collect(Collectors.toMap(Function.identity(), seed -> evaluate(rules, seed)));
    }

    static Stream<Long> seeds() {
        return SEEDS.stream();
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void everyRuleKeepsItsLowerBounds(long seed) {
        assertThat(scoresBySeed.get(seed)).hasSize(RULES_IN_FORCE).allSatisfy(score -> {
            assertThat(score.patterns()).as("patterns of %s", score.ruleId()).isPositive();
            assertThat(score.recall()).as("recall of %s: %s", score.ruleId(), score)
                    .isGreaterThanOrEqualTo(MINIMUM_RECALL);
            assertThat(score.precision()).as("precision of %s: %s", score.ruleId(), score)
                    .isGreaterThanOrEqualTo(MINIMUM_PRECISION);
        });
    }

    /** A change to a rule, its parameters or the traffic changes these tables, and the document with them. */
    @Test
    void theDocumentShowsTheseResults() throws IOException {
        List<RuleScore> totals = scoresBySeed.values().stream().flatMap(Collection::stream)
                .collect(Collectors.groupingBy(RuleScore::ruleId, Collectors.reducing(RuleScore::plus)))
                .values().stream().flatMap(Optional::stream)
                .sorted(Comparator.comparing(RuleScore::ruleId)).toList();

        assertThat(Files.readString(DOCUMENT, StandardCharsets.UTF_8))
                .contains(table(scoresBySeed.get(SEEDS.getFirst())))
                .contains(table(totals));
    }

    private static List<RuleScore> evaluate(RuleSet rules, long seed) {
        GeneratedTraffic traffic = LabelledTraffic.generate(LabelledTraffic.settings(seed));
        List<RaisedAlert> alerts = LabelledTraffic.detect(traffic, rules, stateDirectory.resolve(Long.toString(seed)));
        return rules.references().stream()
                .map(rule -> RuleScore.of(rule.ruleId().value(), traffic.labels(), alerts))
                .toList();
    }

    private static String table(List<RuleScore> scores) {
        return scores.stream().map(score -> "| %s | %d | %d | %d | %d | %d | %d | %d | %s | %s | %s |%n".formatted(
                        score.ruleId(), score.patterns(), score.found(), score.alerts(), score.truePositives(),
                        score.falsePositives(), score.onNearMisses(), score.besideOtherPatterns(), score.precision(),
                        score.recall(), score.f1()))
                .collect(Collectors.joining("", TABLE_HEAD, ""));
    }
}
