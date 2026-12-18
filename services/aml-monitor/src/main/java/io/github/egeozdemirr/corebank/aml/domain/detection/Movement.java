package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import java.time.Instant;
import java.util.Objects;

/** A posted transfer seen from one of its accounts: money leaving it or arriving. */
public record Movement(EventId eventId, TransferId transferId, AccountId account, Direction direction, Money amount,
                       Instant at) implements AccountActivity {

    public Movement {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(at, "at");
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
