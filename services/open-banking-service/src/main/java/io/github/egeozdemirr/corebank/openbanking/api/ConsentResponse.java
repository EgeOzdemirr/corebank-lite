package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentStatus;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A consent as its customer and its third party see it: identifiers, scopes, times and status only. */
public record ConsentResponse(UUID id, UUID customerId, String tppClientId, Set<ConsentScope> scopes,
                              List<UUID> accountIds, Instant validUntil, ConsentStatus status, Instant receivedAt,
                              Instant authorisationDeadline, Instant statusChangedAt) {

    public ConsentResponse {
        scopes = Set.copyOf(scopes);
        accountIds = List.copyOf(accountIds);
    }

    static ConsentResponse from(Consent consent) {
        ConsentRequest request = consent.request();
        return new ConsentResponse(consent.id().value(), request.customerId().value(), request.tppClientId().value(),
                request.scopes(), request.accounts().ids().stream().map(AccountId::value).toList(),
                request.validUntil(), consent.status(), consent.receivedAt(), consent.authorisationDeadline(),
                consent.statusChangedAt());
    }
}
