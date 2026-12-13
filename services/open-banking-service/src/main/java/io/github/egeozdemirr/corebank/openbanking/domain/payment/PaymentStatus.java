package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import java.util.Map;
import java.util.Set;

/**
 * The life of a payment (ADR-0026). A received payment is authorised or rejected by the customer, or expires when the
 * customer does not answer in time. Once authorised it is AUTHORISING until transfer-service answers: AUTHORISED with
 * the transfer it created, or FAILED with the code it refused for. What happens to the transfer afterwards (a checker,
 * the posting) is the transfer's status, read from transfer-service. AUTHORISED, REJECTED, EXPIRED and FAILED are
 * final.
 */
public enum PaymentStatus {
    RECEIVED,
    AUTHORISING,
    AUTHORISED,
    REJECTED,
    EXPIRED,
    FAILED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> NEXT = Map.of(
            RECEIVED, Set.of(AUTHORISING, REJECTED, EXPIRED),
            AUTHORISING, Set.of(AUTHORISED, FAILED),
            AUTHORISED, Set.of(),
            REJECTED, Set.of(),
            EXPIRED, Set.of(),
            FAILED, Set.of());

    public boolean canBecome(PaymentStatus next) {
        return NEXT.get(this).contains(next);
    }

    public boolean isFinal() {
        return NEXT.get(this).isEmpty();
    }
}
