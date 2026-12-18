package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the rules remember of one account (ADR-0028): its opening, its transfers for as long as a rule needs them, the
 * time of its latest transfer, and up to when each rule has already raised an alert on it. Identifiers, amounts and
 * times only. Immutable: recording an activity returns a new history.
 */
public final class AccountHistory {

    private final AccountId account;
    private final AccountOpening opening;
    private final List<Movement> movements;
    private final Instant latestMovementAt;
    private final Map<RuleId, Instant> alertedUntil;

    private AccountHistory(AccountId account, AccountOpening opening, List<Movement> movements,
                           Instant latestMovementAt, Map<RuleId, Instant> alertedUntil) {
        this.account = Objects.requireNonNull(account, "account");
        this.opening = opening;
        this.movements = List.copyOf(Objects.requireNonNull(movements, "movements").stream()
                .sorted(AccountActivity.CHRONOLOGICAL).toList());
        this.latestMovementAt = latestMovementAt;
        this.alertedUntil = Map.copyOf(Objects.requireNonNull(alertedUntil, "alertedUntil"));
        Stream.concat(Stream.ofNullable(opening), this.movements.stream()).forEach(this::requireOwn);
    }

    /** An account nothing is known about yet. */
    public static AccountHistory empty(AccountId account) {
        return new AccountHistory(account, null, List.of(), null, Map.of());
    }

    /** A history as it was stored. */
    public static AccountHistory restored(AccountId account, Optional<AccountOpening> opening,
                                          List<Movement> movements, Optional<Instant> latestMovementAt,
                                          Map<RuleId, Instant> alertedUntil) {
        return new AccountHistory(account, opening.orElse(null), movements, latestMovementAt.orElse(null),
                alertedUntil);
    }

    public AccountId account() {
        return account;
    }

    public Optional<AccountOpening> opening() {
        return Optional.ofNullable(opening);
    }

    /** The transfers still remembered, in event-time order. */
    public List<Movement> movements() {
        return movements;
    }

    public Optional<Instant> latestMovementAt() {
        return Optional.ofNullable(latestMovementAt);
    }

    public Map<RuleId, Instant> alertedUntil() {
        return alertedUntil;
    }

    /** The remembered transfers that are not yet part of an alert of the rule. */
    public List<Movement> unalerted(RuleId rule) {
        return movements.stream().filter(movement -> isUnalerted(rule, movement.at())).toList();
    }

    /** Whether something at this time comes after every alert of the rule on this account. */
    public boolean isUnalerted(RuleId rule, Instant at) {
        Instant until = alertedUntil.get(rule);
        return until == null || at.isAfter(until);
    }

    /** The latest known activity, opening or transfer, before the given time. */
    public Optional<Instant> lastActivityBefore(Instant at) {
        Stream<Instant> remembered = movements.stream().map(Movement::at);
        return Stream.of(Stream.ofNullable(opening).map(AccountOpening::at), Stream.ofNullable(latestMovementAt),
                        remembered)
                .flatMap(times -> times)
                .filter(time -> time.isBefore(at))
                .max(Instant::compareTo);
    }

    /**
     * The history as it stood just before a remembered transfer: the opening, the transfers before it in event time and
     * the alerts so far. Used to evaluate the transfer again after a late opening.
     */
    public AccountHistory before(Movement movement) {
        List<Movement> earlier = movements.stream()
                .filter(known -> AccountActivity.CHRONOLOGICAL.compare(known, movement) < 0)
                .toList();
        Instant latestEarlier = earlier.isEmpty() ? null : earlier.getLast().at();
        return new AccountHistory(account, opening, earlier, latestEarlier, alertedUntil);
    }

    /** Whether this opening is news to a history that already holds transfers at or after it. */
    public boolean learnsOpeningLate(AccountOpening opened) {
        return opening == null && movements.stream().anyMatch(movement -> !movement.at().isBefore(opened.at()));
    }

    /** The rule has raised an alert on this account up to this time. */
    public AccountHistory alerted(RuleId rule, Instant until) {
        Map<RuleId, Instant> alerted = Stream.concat(alertedUntil.entrySet().stream(),
                        Stream.of(Map.entry(rule, until)))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                        (earlier, later) -> later.isAfter(earlier) ? later : earlier));
        return new AccountHistory(account, opening, movements, latestMovementAt, alerted);
    }

    /**
     * The history with the activity recorded: the first opening is kept, a transfer seen twice is recorded once, and
     * transfers older than {@code memory} before the latest one are forgotten.
     */
    public AccountHistory with(AccountActivity activity, Duration memory) {
        requireOwn(activity);
        return switch (activity) {
            case AccountOpening opened -> new AccountHistory(account, earliest(opened), movements, latestMovementAt,
                    alertedUntil);
            case Movement movement -> withMovement(movement, memory);
        };
    }

    private AccountOpening earliest(AccountOpening opened) {
        return opening == null || opened.at().isBefore(opening.at()) ? opened : opening;
    }

    private AccountHistory withMovement(Movement movement, Duration memory) {
        Instant latest = latestMovementAt == null || movement.at().isAfter(latestMovementAt) ? movement.at()
                : latestMovementAt;
        Instant forgetBefore = latest.minus(memory);
        List<Movement> remembered = Stream.concat(movements.stream().filter(known -> !known.equals(movement)),
                        Stream.of(movement))
                .filter(known -> !known.at().isBefore(forgetBefore))
                .toList();
        return new AccountHistory(account, opening, remembered, latest, alertedUntil);
    }

    private void requireOwn(AccountActivity activity) {
        if (!account.equals(activity.account())) {
            throw new IllegalArgumentException("an activity of another account");
        }
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AccountHistory history && account.equals(history.account)
                && Objects.equals(opening, history.opening) && movements.equals(history.movements)
                && Objects.equals(latestMovementAt, history.latestMovementAt)
                && alertedUntil.equals(history.alertedUntil);
    }

    @Override
    public int hashCode() {
        return Objects.hash(account, opening, movements, latestMovementAt, alertedUntil);
    }

    /** Counts only: the history holds no personal data, but a log needs none of it either. */
    @Override
    public String toString() {
        return "AccountHistory[account=" + account + ", movements=" + movements.size() + "]";
    }
}
