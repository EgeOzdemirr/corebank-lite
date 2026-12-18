package io.github.egeozdemirr.corebank.aml.domain.detection;

import static io.github.egeozdemirr.corebank.aml.support.TestActivities.hours;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.support.TestActivities;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** R02 v1: at least 90% of an incoming 25,000.00 or more leaves within 24 hours. */
class PassThroughRuleTest {

    private final TransactionRule rule = TransactionRules.of(TestRules.passThrough(1));
    private final TestActivities account = new TestActivities();

    @Test
    void mostOfALargeIncomingAmountLeavingSoon_matches() {
        Movement incoming = account.in("40000.00", hours(0));
        Movement first = account.out("20000.00", hours(2));
        Movement second = account.out("16000.00", hours(5));

        Optional<Match> match = rule.evaluate(account.history(incoming, first), second);

        assertThat(match).hasValueSatisfying(found -> {
            assertThat(found.triggering()).containsExactly(incoming, first, second);
            assertThat(found.counted()).containsExactly(first, second);
            assertThat(found.threshold()).isEqualTo(TestRules.lira("36000.00"));
            assertThat(found.window()).isEqualTo(new DetectionWindow(incoming.at(), second.at()));
        });
    }

    @Test
    void lessThanTheShareLeaving_doesNotMatch() {
        Movement incoming = account.in("40000.00", hours(0));

        assertThat(rule.evaluate(account.history(incoming), account.out("35999.99", hours(2)))).isEmpty();
    }

    /** Near miss: the money leaves, but later than the window. */
    @Test
    void leavingAfterTheWindow_doesNotMatch() {
        assertThat(rule.evaluate(account.history(account.in("40000.00", hours(0))),
                account.out("40000.00", hours(25)))).isEmpty();
    }

    @Test
    void aSmallIncomingAmount_isNotFollowed() {
        assertThat(rule.evaluate(account.history(account.in("24999.99", hours(0))),
                account.out("24999.99", hours(1)))).isEmpty();
    }

    @Test
    void moneyThatLeftBeforeItArrived_doesNotCount() {
        Movement earlier = account.out("40000.00", hours(0));

        assertThat(rule.evaluate(account.history(earlier), account.in("40000.00", hours(1)))).isEmpty();
    }

    /** Events of different topics can arrive out of order: the incoming transfer can be seen last. */
    @Test
    void incomingSeenAfterTheOutgoing_matches() {
        Movement outgoing = account.out("39000.00", hours(3));
        Movement incoming = account.in("40000.00", hours(1));

        assertThat(rule.evaluate(account.history(outgoing), incoming))
                .hasValueSatisfying(found -> assertThat(found.triggering()).containsExactly(incoming, outgoing));
    }

    @Test
    void aMatchWithoutTheLatestTransfer_isNotRaisedByIt() {
        Movement incoming = account.in("40000.00", hours(0));
        Movement outgoing = account.out("40000.00", hours(1));

        assertThat(rule.evaluate(account.history(incoming, outgoing), account.out("10.00", hours(30)))).isEmpty();
        assertThat(rule.evaluate(account.history(incoming, outgoing), account.opened(hours(2)))).isEmpty();
    }
}
