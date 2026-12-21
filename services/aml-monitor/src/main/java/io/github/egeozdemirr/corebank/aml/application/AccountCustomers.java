package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import java.time.Instant;

/** Which customer each account belongs to, as the accounts' openings say (ADR-0028); identifiers only. */
public interface AccountCustomers {

    /** @return whether the account was recorded now; false when it was recorded already */
    boolean record(AccountId account, CustomerId customer, Instant openedAt, Instant recordedAt);
}
