package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import java.time.Instant;
import java.util.Comparator;

/**
 * What happened to one account, as the rules see it (ADR-0028): its opening, or money moving in or out. Identifiers,
 * amounts and times only, never a name or IBAN: these are kept in Kafka Streams state.
 */
public sealed interface AccountActivity permits AccountOpening, Movement {

    /** Event time, then event id: the same activities are always in the same order. */
    Comparator<AccountActivity> CHRONOLOGICAL = Comparator.comparing(AccountActivity::at)
            .thenComparing(activity -> activity.eventId().value());

    /** The event this activity was read from. */
    EventId eventId();

    AccountId account();

    /** When it happened. */
    Instant at();
}
