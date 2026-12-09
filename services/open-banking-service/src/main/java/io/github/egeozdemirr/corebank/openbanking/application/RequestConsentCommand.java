package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** A third party's request for a customer's consent; the third party comes from its token, never from the body. */
public record RequestConsentCommand(TppClientId tpp, CustomerId customer, Set<ConsentScope> scopes,
                                    List<AccountId> accounts, Instant validUntil) {

    public RequestConsentCommand {
        scopes = Set.copyOf(scopes);
        accounts = List.copyOf(accounts);
    }
}
