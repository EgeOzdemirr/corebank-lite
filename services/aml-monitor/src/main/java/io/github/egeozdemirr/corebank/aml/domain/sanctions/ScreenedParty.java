package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A name an event gives the holder of an account, to be screened (ADR-0031): a transfer's beneficiary, on its target
 * account, or the holder of an account just opened. It lives only while the event is screened: it is never stored,
 * published or logged, and {@link PartyName} masks itself. {@code transfers} holds the transfer, if the event is one,
 * and {@code amount} its amount, zero for an opening.
 */
public record ScreenedParty(EventId event, Instant occurredAt, AccountId account, List<TransferId> transfers,
                            Money amount, PartyName name) {

    private static final int MAXIMUM_TRANSFERS = 1;

    public ScreenedParty {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(account, "account");
        transfers = List.copyOf(Objects.requireNonNull(transfers, "transfers"));
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(name, "name");
        if (transfers.size() > MAXIMUM_TRANSFERS) {
            throw new IllegalArgumentException("A screened name comes from one event, with one transfer at most");
        }
    }
}
