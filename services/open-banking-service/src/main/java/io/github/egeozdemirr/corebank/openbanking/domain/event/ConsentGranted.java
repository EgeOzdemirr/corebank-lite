package io.github.egeozdemirr.corebank.openbanking.domain.event;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import java.time.Instant;
import java.util.List;

/** A customer authorised a third party's consent. Identifiers only: no name, IBAN or TCKN (ADR-0026). */
public record ConsentGranted(ConsentId consentId, CustomerId customerId, TppClientId tppClientId,
                             List<ConsentScope> scopes, List<AccountId> accountIds, Instant validUntil,
                             Instant grantedAt) {

    public ConsentGranted {
        scopes = List.copyOf(scopes);
        accountIds = List.copyOf(accountIds);
    }
}
