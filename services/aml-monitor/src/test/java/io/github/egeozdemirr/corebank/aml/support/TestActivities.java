package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountActivity;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountHistory;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountOpening;
import io.github.egeozdemirr.corebank.aml.domain.detection.Direction;
import io.github.egeozdemirr.corebank.aml.domain.detection.Movement;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** One synthetic account's activities, at times counted from a fixed start. */
public final class TestActivities {

    public static final Instant START = Instant.parse("2026-11-02T08:00:00Z");
    /** Long enough for every rule in tests. */
    public static final Duration MEMORY = Duration.ofDays(2);

    private final AccountId account = new AccountId(UUID.randomUUID());

    public AccountId account() {
        return account;
    }

    public AccountHistory empty() {
        return AccountHistory.empty(account);
    }

    public AccountOpening opened(Duration after) {
        return new AccountOpening(new EventId(UUID.randomUUID()), account, START.plus(after));
    }

    public Movement out(String amount, Duration after) {
        return movement(Direction.OUTGOING, amount, after);
    }

    public Movement in(String amount, Duration after) {
        return movement(Direction.INCOMING, amount, after);
    }

    public Movement movement(Direction direction, String amount, Duration after) {
        return movement(direction, TestRules.lira(amount), after);
    }

    public Movement movement(Direction direction, Money amount, Duration after) {
        return movement(direction, amount, after, new AccountId(UUID.randomUUID()));
    }

    /** Money sent to this other account. */
    public Movement outTo(AccountId counterparty, String amount, Duration after) {
        return movement(Direction.OUTGOING, TestRules.lira(amount), after, counterparty);
    }

    /** Money that came from this other account. */
    public Movement inFrom(AccountId counterparty, String amount, Duration after) {
        return movement(Direction.INCOMING, TestRules.lira(amount), after, counterparty);
    }

    /** Each movement is with an account of its own unless one is given. */
    public Movement movement(Direction direction, Money amount, Duration after, AccountId counterparty) {
        return new Movement(new EventId(UUID.randomUUID()), new TransferId(UUID.randomUUID()), account, direction,
                amount, START.plus(after), counterparty);
    }

    /** The account's history after these activities, in the order given. */
    public AccountHistory history(AccountActivity... activities) {
        AccountHistory history = empty();
        for (AccountActivity activity : activities) {
            history = history.with(activity, MEMORY);
        }
        return history;
    }

    public static Duration hours(long hours) {
        return Duration.ofHours(hours);
    }

    public static Duration days(long days) {
        return Duration.ofDays(days);
    }
}
