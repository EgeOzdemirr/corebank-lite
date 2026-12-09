package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidConsentException;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** What a third party asks a customer to consent to, before any rule about time is applied. */
public record ConsentRequest(CustomerId customerId, TppClientId tppClientId, Set<ConsentScope> scopes,
                             ConsentedAccounts accounts, Instant validUntil) {

    public ConsentRequest {
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(tppClientId, "tppClientId");
        Objects.requireNonNull(accounts, "accounts");
        Objects.requireNonNull(validUntil, "validUntil");
        if (scopes == null || scopes.isEmpty()) {
            throw new InvalidConsentException("A consent has at least one scope");
        }
        scopes = Collections.unmodifiableSet(EnumSet.copyOf(scopes));
    }

    public static ConsentRequest of(CustomerId customerId, TppClientId tppClientId, Set<ConsentScope> scopes,
                                    List<AccountId> accounts, Instant validUntil) {
        return new ConsentRequest(customerId, tppClientId, scopes, new ConsentedAccounts(accounts), validUntil);
    }
}
