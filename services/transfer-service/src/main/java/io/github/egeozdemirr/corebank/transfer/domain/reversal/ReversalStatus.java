package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import java.util.Map;
import java.util.Set;

/**
 * Lifecycle of a reversal: PENDING_APPROVAL -> APPROVED -> POSTED, or REJECTED by a checker (from PENDING_APPROVAL)
 * or by the ledger's definite refusal (from APPROVED). There is no expiry: a request waits until someone decides
 * (ADR-0016). POSTED and REJECTED are final.
 */
public enum ReversalStatus {
    PENDING_APPROVAL,
    APPROVED,
    POSTED,
    REJECTED;

    private static final Map<ReversalStatus, Set<ReversalStatus>> NEXT_STATUSES = Map.of(
            PENDING_APPROVAL, Set.of(APPROVED, REJECTED),
            APPROVED, Set.of(POSTED, REJECTED),
            POSTED, Set.of(),
            REJECTED, Set.of());

    public boolean canMoveTo(ReversalStatus target) {
        return NEXT_STATUSES.get(this).contains(target);
    }

    /** Still under way: a transfer may have at most one such reversal at a time. */
    public boolean isActive() {
        return this == PENDING_APPROVAL || this == APPROVED;
    }
}
