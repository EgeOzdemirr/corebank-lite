package io.github.egeozdemirr.corebank.aml.domain.detection;

import static io.github.egeozdemirr.corebank.aml.support.TestActivities.MEMORY;
import static io.github.egeozdemirr.corebank.aml.support.TestActivities.days;
import static io.github.egeozdemirr.corebank.aml.support.TestActivities.hours;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.support.TestActivities;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AccountHistoryTest {

    private static final RuleId R01 = new RuleId("R01");
    private final TestActivities account = new TestActivities();

    @Test
    void keepsTheFirstOpening() {
        AccountOpening first = account.opened(days(0));

        assertThat(account.history(account.opened(days(3)), first, account.opened(days(5))).opening())
                .contains(first);
    }

    @Test
    void aTransferSeenTwice_isRecordedOnce_inEventTimeOrder() {
        Movement later = account.out("10", hours(2));
        Movement earlier = account.in("10", hours(1));

        assertThat(account.history(later, earlier, later).movements()).containsExactly(earlier, later);
    }

    @Test
    void forgetsTransfersOlderThanItsMemory_butNotTheTimeOfTheLatest() {
        Movement old = account.out("10", days(0));
        Movement recent = account.out("10", days(3));

        AccountHistory history = account.history(old, recent);

        assertThat(history.movements()).containsExactly(recent);
        assertThat(history.lastActivityBefore(recent.at())).isEmpty();
        assertThat(history.lastActivityBefore(recent.at().plusSeconds(1))).contains(recent.at());
    }

    @Test
    void lastActivity_isTheLatestOpeningOrTransferBeforeTheTime() {
        AccountOpening opening = account.opened(days(0));
        Movement transfer = account.in("10", days(1));
        AccountHistory history = account.history(opening, transfer);

        assertThat(history.lastActivityBefore(transfer.at())).contains(opening.at());
        assertThat(history.lastActivityBefore(transfer.at().plusSeconds(1))).contains(transfer.at());
        assertThat(history.lastActivityBefore(opening.at())).isEmpty();
    }

    @Test
    void alertedUntil_onlyMovesForward_perRule() {
        Instant earlier = TestActivities.START;
        Instant later = earlier.plus(hours(5));
        Movement before = account.out("10", hours(5));
        Movement after = account.out("10", hours(6));

        AccountHistory history = account.history(before, after).alerted(R01, later).alerted(R01, earlier);

        assertThat(history.alertedUntil()).containsExactly(Map.entry(R01, later));
        assertThat(history.unalerted(R01)).containsExactly(after);
        assertThat(history.unalerted(new RuleId("R02"))).containsExactly(before, after);
        assertThat(history.isUnalerted(R01, later)).isFalse();
    }

    @Test
    void unalertedMovementsWithTheLatest_addTheLatestOnce_inEventTimeOrder() {
        Movement alerted = account.out("10", hours(1));
        Movement remembered = account.out("10", hours(4));
        Movement seenAgain = account.out("10", hours(3));
        Movement arrivedLate = account.in("10", hours(2));

        AccountHistory history = account.history(alerted, remembered, seenAgain)
                .alerted(R01, TestActivities.START.plus(hours(1)));

        assertThat(UnalertedMovements.withLatest(history, R01, seenAgain)).containsExactly(seenAgain, remembered);
        assertThat(UnalertedMovements.withLatest(history, R01, arrivedLate))
                .containsExactly(arrivedLate, seenAgain, remembered);
    }

    @Test
    void anotherAccountsActivity_isRefused() {
        Movement foreign = new TestActivities().out("10", hours(0));

        assertThatIllegalArgumentException().isThrownBy(() -> account.empty().with(foreign, MEMORY));
        assertThatIllegalArgumentException().isThrownBy(() -> AccountHistory.restored(account.account(),
                Optional.empty(), List.of(foreign), Optional.empty(), Map.of()));
    }

    @Test
    void equalHistories_areEqual_andPrintNoDetails() {
        Movement transfer = account.out("10", hours(0));
        AccountHistory history = account.history(transfer);
        AccountHistory restored = AccountHistory.restored(account.account(), Optional.empty(), List.of(transfer),
                Optional.of(transfer.at()), Map.of());

        assertThat(restored).isEqualTo(history).hasSameHashCodeAs(history).isNotEqualTo(account.empty());
        assertThat(history).hasToString("AccountHistory[account=" + account.account() + ", movements=1]");
    }

    @Test
    void before_isTheHistoryAsItStoodBeforeTheTransfer() {
        AccountOpening opening = account.opened(hours(0));
        Movement first = account.out("10", hours(1));
        Movement second = account.out("20", hours(2));
        AccountHistory history = account.history(opening, first, second)
                .alerted(R01, TestActivities.START.plus(hours(1)));

        AccountHistory before = history.before(second);

        assertThat(before.opening()).contains(opening);
        assertThat(before.movements()).containsExactly(first);
        assertThat(before.latestMovementAt()).contains(first.at());
        assertThat(before.alertedUntil()).isEqualTo(history.alertedUntil());
        assertThat(history.before(first).latestMovementAt()).isEmpty();
    }

    @Test
    void learnsOpeningLate_onlyWithoutAnOpeningAndWithTransfersAtOrAfterIt() {
        AccountOpening opening = account.opened(hours(5));

        assertThat(account.history(account.out("10", hours(5))).learnsOpeningLate(opening))
                .isTrue();
        assertThat(account.history(account.out("10", hours(4))).learnsOpeningLate(opening))
                .isFalse();
        assertThat(account.empty().learnsOpeningLate(opening)).isFalse();
        assertThat(account.history(account.opened(hours(0)),
                account.out("10", hours(6))).learnsOpeningLate(opening)).isFalse();
    }
}
