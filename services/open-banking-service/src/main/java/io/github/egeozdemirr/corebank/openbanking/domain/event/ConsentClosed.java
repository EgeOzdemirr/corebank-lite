package io.github.egeozdemirr.corebank.openbanking.domain.event;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import java.time.Instant;
import java.util.Objects;

/**
 * A consent ended for good: rejected, revoked or expired (ADR-0026). Identifiers only.
 *
 * @param reason         the final status it reached: {@code REJECTED}, {@code REVOKED} or {@code EXPIRED}
 * @param previousStatus {@code AUTHORISED} if the third party had access until {@code closedAt}, else
 *                       {@code RECEIVED}
 */
public record ConsentClosed(ConsentId consentId, CustomerId customerId, TppClientId tppClientId, ConsentStatus reason,
                            ConsentStatus previousStatus, Instant closedAt) {

    public ConsentClosed {
        Objects.requireNonNull(consentId, "consentId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(tppClientId, "tppClientId");
        Objects.requireNonNull(closedAt, "closedAt");
        if (!reason.isFinal() || previousStatus.isFinal()) {
            throw new IllegalArgumentException("A consent closes from an open status into a final one");
        }
    }
}
