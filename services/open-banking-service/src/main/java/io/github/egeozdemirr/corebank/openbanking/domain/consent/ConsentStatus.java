package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import java.util.Map;
import java.util.Set;

/**
 * The life of a consent (ADR-0026). A received consent is authorised or rejected by the customer, or expires when the
 * customer does not answer in time; an authorised one is revoked or expires. Rejected, revoked and expired consents are
 * final.
 */
public enum ConsentStatus {
    RECEIVED,
    AUTHORISED,
    REJECTED,
    REVOKED,
    EXPIRED;

    private static final Map<ConsentStatus, Set<ConsentStatus>> NEXT = Map.of(
            RECEIVED, Set.of(AUTHORISED, REJECTED, EXPIRED),
            AUTHORISED, Set.of(REVOKED, EXPIRED),
            REJECTED, Set.of(),
            REVOKED, Set.of(),
            EXPIRED, Set.of());

    public boolean canBecome(ConsentStatus next) {
        return NEXT.get(this).contains(next);
    }

    public boolean isFinal() {
        return NEXT.get(this).isEmpty();
    }
}
