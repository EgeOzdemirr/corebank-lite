package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A third party's request for a consent. The third party itself comes from its token, never from this body
 * (ADR-0026). Account ids, not IBANs: the third party learned them from the customer.
 */
public record RequestConsentRequest(@NotNull UUID customerId, @NotEmpty Set<ConsentScope> scopes,
                                    @NotEmpty List<UUID> accountIds, @NotNull Instant validUntil) {

    /** A missing list counts as empty, which the validation refuses; a null element makes the body unreadable. */
    public RequestConsentRequest {
        scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
        accountIds = accountIds == null ? List.of() : List.copyOf(accountIds);
    }
}
