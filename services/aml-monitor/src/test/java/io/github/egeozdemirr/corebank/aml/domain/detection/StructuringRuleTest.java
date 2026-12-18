package io.github.egeozdemirr.corebank.aml.domain.detection;

import static io.github.egeozdemirr.corebank.aml.support.TestActivities.hours;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.StructuringParameters;
import io.github.egeozdemirr.corebank.aml.support.TestActivities;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** R01 v1: three transfers out within 24 hours, each from 45,000.00 up to (not including) 50,000.00. */
class StructuringRuleTest {

    private final RuleDefinition definition = TestRules.structuring(1, "1.00");
    private final TransactionRule rule = TransactionRules.of(definition);
    private final TestActivities account = new TestActivities();

    @Test
    void thirdTransferJustBelowTheThreshold_withinTheWindow_matches() {
        Movement first = account.out("45000.00", hours(0));
        Movement second = account.out("49999.99", hours(10));
        Movement third = account.out("47500.00", hours(23));

        Optional<Match> match = rule.evaluate(history(first, second), third);

        assertThat(match).hasValueSatisfying(found -> {
            assertThat(found.triggering()).containsExactly(first, second, third);
            assertThat(found.counted()).containsExactly(first, second, third);
            assertThat(found.window()).isEqualTo(new DetectionWindow(third.at().minus(hours(24)), third.at()));
            assertThat(found.threshold()).isEqualTo(TestRules.lira("50000.00"));
        });
    }

    @Test
    void twoTransfers_areNotEnough() {
        assertThat(rule.evaluate(history(account.out("46000", hours(0))), account.out("46000", hours(1)))).isEmpty();
    }

    /** Near miss: the same transfers spread over more than the window. */
    @Test
    void transfersSpreadBeyondTheWindow_doNotMatch() {
        Movement third = account.out("46000", hours(48));

        assertThat(rule.evaluate(history(account.out("46000", hours(0)), account.out("46000", hours(24))), third))
                .isEmpty();
    }

    @Test
    void amountsOutsideTheBand_doNotCount() {
        Movement belowTheBand = account.out("44999.99", hours(0));
        Movement atTheThreshold = account.out("50000.00", hours(1));

        assertThat(rule.evaluate(history(belowTheBand, atTheThreshold), account.out("46000", hours(2)))).isEmpty();
        assertThat(rule.evaluate(history(account.out("46000", hours(0)), account.out("46000", hours(1))),
                atTheThreshold)).isEmpty();
    }

    @Test
    void incomingTransfers_doNotCount() {
        assertThat(rule.evaluate(history(account.in("46000", hours(0)), account.in("46000", hours(1))),
                account.out("46000", hours(2)))).isEmpty();
        assertThat(rule.evaluate(history(account.out("46000", hours(0)), account.out("46000", hours(1))),
                account.in("46000", hours(2)))).isEmpty();
    }

    @Test
    void transfersInAnotherCurrency_areNeverCompared() {
        Movement euros = account.movement(Direction.OUTGOING,
                new Money(new BigDecimal("46000"), Currency.getInstance("EUR")), hours(2));

        assertThat(rule.evaluate(history(account.out("46000", hours(0)), account.out("46000", hours(1))), euros))
                .isEmpty();
    }

    @Test
    void anOpening_neverMatches() {
        assertThat(rule.evaluate(history(account.out("46000", hours(0)), account.out("46000", hours(1))),
                account.opened(hours(2)))).isEmpty();
    }

    @Test
    void theSameTransferTwice_countsOnce() {
        Movement first = account.out("46000", hours(0));
        Movement second = account.out("46000", hours(1));

        assertThat(rule.evaluate(history(first, second), second)).isEmpty();
    }

    @Test
    void remembersTransfersForItsWindow() {
        assertThat(rule.memory()).isEqualTo(hours(24));
        assertThat(rule.ruleId()).isEqualTo(StructuringParameters.RULE);
    }

    @Test
    void parametersOfAnotherDefinition_areRefused() {
        StructuringParameters other = new StructuringParameters(TestRules.lira("10000"), TestRules.ratio("0.5"),
                TestRules.ratio("1"), hours(1), 2);

        assertThatIllegalArgumentException().isThrownBy(() -> new StructuringRule(definition, other));
    }

    private AccountHistory history(AccountActivity... activities) {
        return account.history(activities);
    }
}
