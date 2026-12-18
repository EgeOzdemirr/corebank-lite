package io.github.egeozdemirr.corebank.aml.domain.detection;

import static io.github.egeozdemirr.corebank.aml.support.TestActivities.hours;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RoundTripParameters;
import io.github.egeozdemirr.corebank.aml.support.TestActivities;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** R06 v1: at least 80% of 25,000.00 or more sent to an account comes back from it within 32 hours. */
class RoundTripRuleTest {

    private final TransactionRule rule = TransactionRules.of(TestRules.roundTrip(1));
    private final TestActivities account = new TestActivities();
    private final AccountId other = new AccountId(UUID.randomUUID());

    @Test
    void mostOfALargeAmountComingBackFromWhereItWent_matches() {
        Movement sent = account.outTo(other, "40000.00", hours(0));
        Movement first = account.inFrom(other, "20000.00", hours(26));
        Movement second = account.inFrom(other, "13000.00", hours(30));

        Optional<Match> match = rule.evaluate(account.history(sent, first), second);

        assertThat(match).hasValueSatisfying(found -> {
            assertThat(found.triggering()).containsExactly(sent, first, second);
            assertThat(found.counted()).containsExactly(first, second);
            assertThat(found.threshold()).isEqualTo(TestRules.lira("32000.00"));
            assertThat(found.window()).isEqualTo(new DetectionWindow(sent.at(), second.at()));
        });
        assertThat(rule.ruleId()).isEqualTo(RoundTripParameters.RULE);
        assertThat(rule.memory()).isEqualTo(hours(32));
    }

    @Test
    void lessThanTheShareComingBack_doesNotMatch() {
        Movement sent = account.outTo(other, "40000.00", hours(0));

        assertThat(rule.evaluate(account.history(sent), account.inFrom(other, "31999.99", hours(2)))).isEmpty();
    }

    /** A longer cycle, A to B to C to A: the money comes back, but from another account than it went to. */
    @Test
    void moneyComingBackFromAnotherAccount_doesNotMatch() {
        Movement sent = account.outTo(other, "40000.00", hours(0));
        AccountId third = new AccountId(UUID.randomUUID());

        assertThat(rule.evaluate(account.history(sent), account.inFrom(third, "40000.00", hours(2)))).isEmpty();
    }

    @Test
    void comingBackAfterTheWindow_doesNotMatch() {
        Movement sent = account.outTo(other, "40000.00", hours(0));

        assertThat(rule.evaluate(account.history(sent), account.inFrom(other, "40000.00", hours(33)))).isEmpty();
    }

    @Test
    void aSmallAmount_isNotFollowed() {
        Movement sent = account.outTo(other, "24999.99", hours(0));

        assertThat(rule.evaluate(account.history(sent), account.inFrom(other, "24999.99", hours(1)))).isEmpty();
    }

    @Test
    void moneyThatCameBeforeItWasSent_doesNotCount() {
        Movement earlier = account.inFrom(other, "40000.00", hours(0));

        assertThat(rule.evaluate(account.history(earlier), account.outTo(other, "40000.00", hours(1)))).isEmpty();
    }

    @Test
    void moneyComingBackInAnotherCurrency_doesNotCount() {
        Movement sent = account.outTo(other, "40000.00", hours(0));
        Movement inEuro = account.movement(Direction.INCOMING,
                new Money(new BigDecimal("40000.00"), Currency.getInstance("EUR")), hours(1), other);

        assertThat(rule.evaluate(account.history(sent), inEuro)).isEmpty();
    }

    /** Events of different partitions can arrive out of order: what was sent can be seen last. */
    @Test
    void sentSeenAfterItCameBack_matches() {
        Movement back = account.inFrom(other, "40000.00", hours(3));
        Movement sent = account.outTo(other, "40000.00", hours(1));

        assertThat(rule.evaluate(account.history(back), sent))
                .hasValueSatisfying(found -> assertThat(found.triggering()).containsExactly(sent, back));
    }

    @Test
    void aMatchWithoutTheLatestTransfer_isNotRaisedByIt() {
        Movement sent = account.outTo(other, "40000.00", hours(0));
        Movement back = account.inFrom(other, "40000.00", hours(1));

        assertThat(rule.evaluate(account.history(sent, back), account.out("10.00", hours(2)))).isEmpty();
        assertThat(rule.evaluate(account.history(sent, back), account.opened(hours(2)))).isEmpty();
    }

    /** A movement remembered from before counterparties were kept is with no account. */
    @Test
    void aMovementWithoutACounterparty_isNoRoundTrip() {
        Movement sent = account.movement(Direction.OUTGOING, TestRules.lira("40000.00"), hours(0), null);

        assertThat(rule.evaluate(account.history(sent), account.inFrom(other, "40000.00", hours(1)))).isEmpty();
    }
}
