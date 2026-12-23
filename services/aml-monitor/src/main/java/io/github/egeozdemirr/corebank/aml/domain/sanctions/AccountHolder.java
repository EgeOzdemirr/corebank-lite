package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

/**
 * The holder of an account, kept so that a new list version can be compared with the name again (ADR-0031, K7): the
 * account, the opening that gave the name, the account's currency and the name. Personal data: stored only encrypted,
 * and {@link PartyName} masks itself.
 */
public record AccountHolder(AccountId account, EventId opening, Currency currency, PartyName name) {

    public AccountHolder {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(opening, "opening");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(name, "name");
    }

    /** The name as its opening gave it, to be screened again at the given time. */
    ScreenedParty screenedAt(Instant at) {
        return new ScreenedParty(opening, at, account, List.of(), Money.zero(currency), name);
    }
}
