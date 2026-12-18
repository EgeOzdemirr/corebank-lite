package io.github.egeozdemirr.corebank.aml.domain.rule;

import static io.github.egeozdemirr.corebank.aml.support.TestRules.LIRA;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RuleValuesTest {

    @ParameterizedTest
    @ValueSource(strings = {"R1", "R001", "X01", "r01", ""})
    void aRuleIdIsRAndTwoDigits(String value) {
        assertThatThrownBy(() -> new RuleId(value)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRuleVersionIsPositive() {
        assertThatThrownBy(() -> new RuleVersion(0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new RuleReference(new RuleId("R01"), new RuleVersion(2))).hasToString("R01 v2");
    }

    @Test
    void aWeightIsPositiveWithTwoDecimals() {
        assertThatThrownBy(() -> new RuleWeight(BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new RuleWeight(new BigDecimal("1.005"))).hasToString("1.00");
    }

    @Test
    void anAmountIsNeverNegativeAndHasTwoDecimals() {
        assertThatThrownBy(() -> new Money(new BigDecimal("-0.01"), LIRA))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new Money(new BigDecimal("50000"), LIRA)).hasToString("50000.00 TRY");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.001", "1.001"})
    void aRatioLiesBetweenZeroAndOne(String value) {
        assertThatThrownBy(() -> new Ratio(new BigDecimal(value))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRatioHasThreeDecimals() {
        assertThat(new Ratio(new BigDecimal("0.9"))).hasToString("0.900");
    }

    @Test
    void theDigestIsSha256OfTheText() {
        assertThat(ParameterDigest.of("abc").hex())
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @ParameterizedTest
    @ValueSource(strings = {"BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD", "abc"})
    void aDigestIsSixtyFourLowercaseHexDigits(String hex) {
        assertThatThrownBy(() -> new ParameterDigest(hex)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void money_addsMultipliesAndComparesInOneCurrency() {
        Money lira = new Money(new BigDecimal("40000.00"), Currency.getInstance("TRY"));
        Money euro = new Money(BigDecimal.ONE, Currency.getInstance("EUR"));

        assertThat(lira.plus(Money.zero(lira.currency()))).isEqualTo(lira);
        assertThat(lira.times(new Ratio(new BigDecimal("0.9"))).amount()).isEqualByComparingTo("36000.00");
        assertThat(lira.isAtLeast(lira)).isTrue();
        assertThat(lira.isBelow(lira.plus(new Money(new BigDecimal("0.01"), lira.currency())))).isTrue();
        assertThat(lira.sameCurrencyAs(euro)).isFalse();
        assertThatThrownBy(() -> lira.plus(euro)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> lira.isAtLeast(euro)).isInstanceOf(IllegalArgumentException.class);
    }
}
