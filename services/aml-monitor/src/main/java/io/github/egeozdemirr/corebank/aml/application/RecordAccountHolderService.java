package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores the holder of an opened account once (ADR-0031, K7). The account's row is what recognises a redelivered
 * opening (ADR-0010). The opening's event id cannot: {@code processed_events} already holds it from the consumer that
 * records the account's customer.
 */
@Service
public class RecordAccountHolderService {

    private final AccountHolders holders;
    private final Clock clock;

    public RecordAccountHolderService(AccountHolders holders, Clock clock) {
        this.holders = holders;
        this.clock = clock;
    }

    /** @return whether the holder was stored now; false for a redelivered opening */
    @Transactional
    public boolean record(AccountHolder holder) {
        return holders.addIfAbsent(holder, clock.instant());
    }
}
