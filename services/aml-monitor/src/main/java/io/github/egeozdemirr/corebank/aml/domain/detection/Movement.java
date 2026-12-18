package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import java.time.Instant;
import java.util.Objects;

/**
 * A posted transfer seen from one of its accounts: money leaving it or arriving, and the account on the other side.
 * The counterparty is null only for a movement remembered in Kafka Streams state before counterparties were kept
 * (rule R06); such a movement is with no account, and is forgotten once no rule needs it.
 */
public record Movement(EventId eventId, TransferId transferId, AccountId account, Direction direction, Money amount,
                       Instant at, AccountId counterparty) implements AccountActivity {

    public Movement {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(at, "at");
    }

    /** Whether the money came from or went to this account. */
    public boolean isWith(AccountId other) {
        return other.equals(counterparty);
    }

    public boolean isOutgoing() {
        return direction == Direction.OUTGOING;
    }

    public boolean isIncoming() {
        return direction == Direction.INCOMING;
    }

    /** At least the threshold, in its currency; a transfer in another currency is never compared with it. */
    public boolean isAtLeast(Money threshold) {
        return amount.sameCurrencyAs(threshold) && amount.isAtLeast(threshold);
    }
}
