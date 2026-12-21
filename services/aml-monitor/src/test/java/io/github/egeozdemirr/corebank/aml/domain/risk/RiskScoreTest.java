package io.github.egeozdemirr.corebank.aml.domain.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** K20: each alert adds its weight, halved every half-life; the breakdown explains the score alert by alert. */
class RiskScoreTest {

    private static final Duration HALF_LIFE = Duration.ofDays(90);
    private static final RiskScoreModel MODEL = new RiskScoreModel(1, HALF_LIFE);
    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");
    private static final CustomerId CUSTOMER = new CustomerId(UUID.randomUUID());

    @Test
    void anAlertCountsInFullWhenNew_halfAfterAHalfLife_aQuarterAfterTwo() {
        assertThat(MODEL.decayAfter(Duration.ZERO)).isEqualByComparingTo("1");
        assertThat(MODEL.decayAfter(HALF_LIFE)).isEqualByComparingTo("0.5");
        assertThat(MODEL.decayAfter(HALF_LIFE.multipliedBy(2))).isEqualByComparingTo("0.25");
        assertThat(MODEL.decayAfter(HALF_LIFE.dividedBy(2))).isEqualByComparingTo("0.707107");
        assertThat(MODEL.decayAfter(HALF_LIFE)).hasScaleOf(RiskScoreModel.DECAY_SCALE);
    }

    /** An alert whose window ends after the time asked about is not made heavier than its weight. */
    @Test
    void anAlertFromTheFuture_countsInFull() {
        assertThat(MODEL.decayAfter(Duration.ofHours(-5))).isEqualByComparingTo("1");
    }

    @Test
    void theScoreIsTheSumOfTheContributions_largestFirst() {
        ScoredAlert old = alert("R02", "2.00", NOW.minus(HALF_LIFE));
        ScoredAlert recent = alert("R01", "1.50", NOW);
        ScoredAlert older = alert("R06", "1.50", NOW.minus(HALF_LIFE.multipliedBy(2)));

        RiskScore score = RiskScore.of(CUSTOMER, MODEL, NOW, List.of(old, recent, older));

        assertThat(score.score()).isEqualTo(new BigDecimal("2.88"));
        assertThat(score.contributions()).extracting(RiskContribution::alert).containsExactly(recent, old, older);
        assertThat(score.contributions()).extracting(RiskContribution::contribution)
                .containsExactly(new BigDecimal("1.5000"), new BigDecimal("1.0000"), new BigDecimal("0.3750"));
        assertThat(score.contributions()).extracting(RiskContribution::decay).map(BigDecimal::stripTrailingZeros)
                .containsExactly(BigDecimal.ONE, new BigDecimal("0.5"), new BigDecimal("0.25"));
        assertThat(score.modelVersion()).isEqualTo(1);
        assertThat(score.calculatedAt()).isEqualTo(NOW);
    }

    @Test
    void contributionsOfEqualSize_keepTheOrderOfTheirAlertIds() {
        ScoredAlert first = alert("R01", "1.00", NOW);
        ScoredAlert second = alert("R03", "1.00", NOW);
        List<ScoredAlert> byId = first.alertId().value().compareTo(second.alertId().value()) < 0
                ? List.of(first, second) : List.of(second, first);

        assertThat(RiskScore.of(CUSTOMER, MODEL, NOW, List.of(second, first)).contributions())
                .extracting(RiskContribution::alert).isEqualTo(byId);
    }

    @Test
    void aCustomerWithoutAlerts_scoresZero() {
        assertThat(RiskScore.of(CUSTOMER, MODEL, NOW, List.of()).score()).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void aModelNeedsAPositiveVersionAndAPositiveHalfLifeInWholeSeconds() {
        assertThatIllegalArgumentException().isThrownBy(() -> new RiskScoreModel(0, HALF_LIFE));
        assertThatIllegalArgumentException().isThrownBy(() -> new RiskScoreModel(1, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new RiskScoreModel(1, Duration.ofDays(-1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new RiskScoreModel(1, Duration.ofMillis(1500)));
    }

    private static ScoredAlert alert(String rule, String weight, Instant detectedAt) {
        return new ScoredAlert(new AlertId(UUID.randomUUID()), new RuleReference(new RuleId(rule), new RuleVersion(1)),
                new RuleWeight(new BigDecimal(weight)), detectedAt);
    }
}
