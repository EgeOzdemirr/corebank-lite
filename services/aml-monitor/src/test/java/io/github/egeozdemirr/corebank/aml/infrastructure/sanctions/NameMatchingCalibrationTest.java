package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchThreshold;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameMatcher;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameNormaliser;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NormalisedName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.Similarity;
import io.github.egeozdemirr.corebank.aml.infrastructure.rule.RulesProperties;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.NameVariants.Kind;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.NameVariants.LabelledName;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.YamlSettings;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * The precision and recall curve of name matching on the labelled variants of the shipped lists, and the threshold it
 * gives (ADR-0031, K8). Every variant is screened against every listed name; an entry whose best name reaches the
 * threshold is an alert. An alert on an entry the variant names is a true positive, any other alert a false positive;
 * a matching variant with no alert on its entries is a miss. The threshold is the one with the highest recall among
 * those that meet the rules' lower bounds (recall at least 0.90, precision at least 0.80, K9), then the highest
 * precision, then the lowest: a missed sanctioned party is the costlier error, and of thresholds the set cannot tell
 * apart the lowest leaves the most room for spellings it lacks. ADR-0031 shows the curve; this test keeps it, and
 * R05's match threshold in aml-rules.yml, equal to it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NameMatchingCalibrationTest {

    private static final Path ADR = Path.of("../../docs/adr/0031-sanctions-screening.md");
    private static final BigDecimal MINIMUM_RECALL = new BigDecimal("0.90");
    private static final BigDecimal MINIMUM_PRECISION = new BigDecimal("0.80");
    private static final int LOWEST_THRESHOLD_PERCENT = 80;
    private static final int HIGHEST_THRESHOLD_PERCENT = 99;
    private static final int RATIO_SCALE = 3;

    private final ConfiguredNameMatching matching = new ConfiguredNameMatching();
    private final NameNormaliser normaliser = matching.normaliser();
    private final NameMatcher matcher = new NameMatcher(new JaroWinklerTokenSimilarity());
    private List<Screened> screened;

    @BeforeAll
    void screenEveryVariant() {
        List<SanctionsList> lists = ShippedLists.lists();
        List<ListedEntry> listed = lists.stream().flatMap(list -> list.entries().stream()).map(this::listed).toList();
        screened = new NameVariants(normaliser).of(lists).stream()
                .map(variant -> new Screened(variant, scores(normaliser.normalise(variant.name()), listed)))
                .toList();
    }

    @Test
    void theCurve_andTheThresholdItGives_areTheOnesInTheAdr() throws IOException {
        List<CurvePoint> curve = IntStream.rangeClosed(LOWEST_THRESHOLD_PERCENT, HIGHEST_THRESHOLD_PERCENT)
                .mapToObj(percent -> point(new MatchThreshold(BigDecimal.valueOf(percent, 2))))
                .toList();
        CurvePoint chosen = curve.stream()
                .filter(point -> point.recall().compareTo(MINIMUM_RECALL) >= 0)
                .filter(point -> point.precision().compareTo(MINIMUM_PRECISION) >= 0)
                .max(Comparator.comparing(CurvePoint::recall).thenComparing(CurvePoint::precision)
                        .thenComparing(point -> point.threshold().value(), Comparator.reverseOrder()))
                .orElseThrow(() -> new AssertionError("No threshold meets the lower bounds:\n" + curveTable(curve)));

        assertThat(Files.readString(ADR, StandardCharsets.UTF_8))
                .contains(variantSummary())
                .contains(curveTable(curve))
                .contains("The threshold this gives is **%s**".formatted(chosen.threshold()))
                .contains(kindTable(chosen.threshold()));
        assertThat(YamlSettings.bind("aml-rules.yml", "corebank.aml.rules", RulesProperties.class)
                .sanctionsScreening().matchThreshold())
                .as("R05's match threshold in aml-rules.yml is the one the curve gives")
                .isEqualByComparingTo(chosen.threshold().value());
    }

    private CurvePoint point(MatchThreshold threshold) {
        int truePositives = 0;
        int falsePositives = 0;
        int matches = 0;
        for (Screened variant : screened) {
            Set<ListEntryId> alerted = variant.alerted(threshold);
            Set<ListEntryId> named = variant.variant().namedEntries();
            if (variant.variant().kind().match()) {
                matches++;
                truePositives += alerted.stream().anyMatch(named::contains) ? 1 : 0;
            }
            falsePositives += (int) alerted.stream().filter(entry -> !named.contains(entry)).count();
        }
        return new CurvePoint(threshold, truePositives, falsePositives, matches);
    }

    private String variantSummary() {
        long matches = screened.stream().filter(variant -> variant.variant().kind().match()).count();
        return "The set has **%d** variants: **%d** that name a listed party and **%d** that do not.".formatted(
                screened.size(), matches, screened.size() - matches);
    }

    private static String curveTable(List<CurvePoint> curve) {
        StringBuilder table = new StringBuilder("""
                | Threshold | Alerts | True positives | False positives | Precision | Recall | F1 |
                | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
                """);
        for (CurvePoint point : curve) {
            table.append("| %s | %d | %d | %d | %s | %s | %s |%n".formatted(point.threshold(),
                    point.truePositives() + point.falsePositives(), point.truePositives(), point.falsePositives(),
                    point.precision(), point.recall(), point.f1()));
        }
        return table.toString();
    }

    /** At the chosen threshold: how many variants of each kind raise an alert on a party they do or do not name. */
    private String kindTable(MatchThreshold threshold) {
        Map<Kind, List<Screened>> byKind = screened.stream().collect(Collectors.groupingBy(
                variant -> variant.variant().kind(), LinkedHashMap::new, Collectors.toList()));
        StringBuilder table = new StringBuilder("""
                | Variant | Names the party | Variants | Alert on the party named | Alert on another party |
                | --- | --- | ---: | ---: | ---: |
                """);
        for (Kind kind : Kind.values()) {
            List<Screened> variants = byKind.getOrDefault(kind, List.of());
            long found = variants.stream().filter(variant -> variant.alerted(threshold).stream()
                    .anyMatch(variant.variant().namedEntries()::contains)).count();
            long wrong = variants.stream().filter(variant -> variant.alerted(threshold).stream()
                    .anyMatch(entry -> !variant.variant().namedEntries().contains(entry))).count();
            table.append("| %s | %s | %d | %d | %d |%n".formatted(kind.name(), kind.match() ? "yes" : "no",
                    variants.size(), found, wrong));
        }
        return table.toString();
    }

    private Map<ListEntryId, Similarity> scores(NormalisedName name, List<ListedEntry> listed) {
        Map<ListEntryId, Similarity> scores = new LinkedHashMap<>();
        for (ListedEntry entry : listed) {
            scores.put(entry.entryId(), entry.names().stream().map(listedName -> matcher.similarity(name, listedName))
                    .max(Similarity.ORDER).orElse(Similarity.NONE));
        }
        return scores;
    }

    private ListedEntry listed(SanctionsListEntry entry) {
        return new ListedEntry(entry.entryId(), entry.names().stream().map(ListedName::value)
                .map(normaliser::normalise).toList());
    }

    private record ListedEntry(ListEntryId entryId, List<NormalisedName> names) {
    }

    private record Screened(LabelledName variant, Map<ListEntryId, Similarity> scores) {

        Set<ListEntryId> alerted(MatchThreshold threshold) {
            return scores.entrySet().stream().filter(score -> score.getValue().reaches(threshold))
                    .map(Map.Entry::getKey).collect(Collectors.toUnmodifiableSet());
        }
    }

    private record CurvePoint(MatchThreshold threshold, int truePositives, int falsePositives, int matches) {

        BigDecimal precision() {
            int alerts = truePositives + falsePositives;
            return alerts == 0 ? BigDecimal.ONE.setScale(RATIO_SCALE) : ratio(truePositives, alerts);
        }

        BigDecimal recall() {
            return ratio(truePositives, matches);
        }

        BigDecimal f1() {
            BigDecimal sum = precision().add(recall());
            return sum.signum() == 0 ? BigDecimal.ZERO.setScale(RATIO_SCALE)
                    : precision().multiply(recall()).multiply(BigDecimal.TWO).divide(sum, RATIO_SCALE,
                            RoundingMode.HALF_EVEN);
        }

        private static BigDecimal ratio(int part, int whole) {
            return BigDecimal.valueOf(part).divide(BigDecimal.valueOf(whole), RATIO_SCALE, RoundingMode.HALF_EVEN);
        }
    }
}
