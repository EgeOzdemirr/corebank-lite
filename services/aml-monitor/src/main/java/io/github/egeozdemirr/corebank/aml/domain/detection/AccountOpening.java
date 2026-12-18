package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import java.time.Instant;
import java.util.Objects;

/** An account was opened, at the time its {@code AccountOpened} event names. */
public record AccountOpening(EventId eventId, AccountId account, Instant at) implements AccountActivity {

    public AccountOpening {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(at, "at");
    }
}
