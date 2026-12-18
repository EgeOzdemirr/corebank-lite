package io.github.egeozdemirr.corebank.aml.domain.detection;

import static io.github.egeozdemirr.corebank.aml.support.TestActivities.days;
import static io.github.egeozdemirr.corebank.aml.support.TestActivities.hours;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.support.TestActivities;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import org.junit.jupiter.api.Test;

/** R04 v1: 35,000.00 or more out of an account within 7 days of its opening. */
class NewAccountRuleTest {

    private final TransactionRule rule = TransactionRules.of(TestRules.newAccount(1));
    private final TestActivities account = new TestActivities();

    @Test
    void largeTransferSoonAfterOpening_matches() {
        AccountOpening opening = account.opened(hours(0));
        Movement large = account.out("35000.00", days(7));

        assertThat(rule.evaluate(account.history(opening), large)).hasValueSatisfying(found -> {
            assertThat(found.triggering()).containsExactly(opening, large);
            assertThat(found.counted()).containsExactly(large);
            assertThat(found.window()).isEqualTo(new DetectionWindow(opening.at(), large.at()));
        });
    }

    /** Near miss: the same transfer later. */
    @Test
    void largeTransferAfterThePeriod_doesNotMatch() {
        assertThat(rule.evaluate(account.history(account.opened(hours(0))), account.out("90000.00", days(20))))
                .isEmpty();
    }

    @Test
    void anAccountWhoseOpeningIsUnknown_isNotNew() {
        assertThat(rule.evaluate(account.empty(), account.out("90000.00", hours(1)))).isEmpty();
    }

    @Test
    void aTransferBeforeTheOpening_isNotCompared() {
        assertThat(rule.evaluate(account.history(account.opened(days(2))), account.out("90000.00", days(1))))
                .isEmpty();
    }

    @Test
    void smallOrIncomingTransfers_doNotMatch() {
        AccountHistory opened = account.history(account.opened(hours(0)));

        assertThat(rule.evaluate(opened, account.out("34999.99", hours(1)))).isEmpty();
        assertThat(rule.evaluate(opened, account.in("90000.00", hours(1)))).isEmpty();
    }
}
