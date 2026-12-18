package io.github.egeozdemirr.corebank.aml.domain.detection;

import static io.github.egeozdemirr.corebank.aml.support.TestActivities.days;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.support.TestActivities;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** R03 v1: 35,000.00 or more out of an account after 90 days without activity. */
class DormantAccountRuleTest {

    private final TransactionRule rule = TransactionRules.of(TestRules.dormantAccount(1));
    private final TestActivities account = new TestActivities();

    @Test
    void largeTransferAfterTheQuietPeriod_matches() {
        Movement earlier = account.out("100.00", days(0));
        Movement large = account.out("35000.00", days(90));

        assertThat(rule.evaluate(account.history(account.opened(days(-10)), earlier), large))
                .hasValueSatisfying(found -> {
                    assertThat(found.triggering()).containsExactly(large);
                    assertThat(found.counted()).containsExactly(large);
                    assertThat(found.window()).isEqualTo(new DetectionWindow(earlier.at(), large.at()));
                    assertThat(found.threshold()).isEqualTo(TestRules.lira("35000.00"));
                });
    }

    /** The latest transfer is remembered after its details are forgotten. */
    @Test
    void quietSinceAForgottenTransfer_isMeasuredFromIt() {
        AccountHistory history = account.empty().with(account.in("100.00", days(0)), Duration.ZERO);

        assertThat(history.movements()).hasSize(1);
        assertThat(rule.evaluate(history, account.out("35000.00", days(89)))).isEmpty();
        assertThat(rule.evaluate(history, account.out("35000.00", days(91)))).isPresent();
    }

    @Test
    void quietSinceTheOpening_counts() {
        assertThat(rule.evaluate(account.history(account.opened(days(0))), account.out("50000.00", days(120))))
                .isPresent();
    }

    /** Near miss: a shorter quiet period. */
    @Test
    void largeTransferAfterAShorterPause_doesNotMatch() {
        assertThat(rule.evaluate(account.history(account.out("100.00", days(0))), account.out("50000.00", days(30))))
                .isEmpty();
    }

    @Test
    void anAccountNothingIsKnownAbout_isNotCalledDormant() {
        assertThat(rule.evaluate(account.empty(), account.out("50000.00", days(200)))).isEmpty();
    }

    @Test
    void smallOrIncomingTransfers_doNotMatch() {
        AccountHistory quiet = account.history(account.out("100.00", days(0)));

        assertThat(rule.evaluate(quiet, account.out("34999.99", days(100)))).isEmpty();
        assertThat(rule.evaluate(quiet, account.in("50000.00", days(100)))).isEmpty();
        assertThat(rule.evaluate(quiet, account.opened(days(100)))).isEmpty();
    }

    @Test
    void needsNoTransfersRemembered() {
        assertThat(rule.memory()).isZero();
    }
}
