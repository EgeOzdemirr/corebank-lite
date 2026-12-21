package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records an opened account's customer once (ADR-0010, ADR-0028): the account and the event's id are written in one
 * transaction, so a redelivered opening records nothing again. The risk score finds a customer's alerts through it.
 */
@Service
public class RecordAccountCustomerService {

    private final AccountCustomers accountCustomers;
    private final ProcessedEvents processedEvents;
    private final Clock clock;

    public RecordAccountCustomerService(AccountCustomers accountCustomers, ProcessedEvents processedEvents,
                                        Clock clock) {
        this.accountCustomers = accountCustomers;
        this.processedEvents = processedEvents;
        this.clock = clock;
    }

    /** @return whether the account was recorded now; false for a redelivered event or an account recorded already */
    @Transactional
    public boolean record(EventId eventId, AccountId account, CustomerId customer, Instant openedAt) {
        if (processedEvents.isProcessed(eventId)) {
            return false;
        }
        boolean recorded = accountCustomers.record(account, customer, openedAt, clock.instant());
        processedEvents.markProcessed(eventId, clock.instant());
        return recorded;
    }
}
