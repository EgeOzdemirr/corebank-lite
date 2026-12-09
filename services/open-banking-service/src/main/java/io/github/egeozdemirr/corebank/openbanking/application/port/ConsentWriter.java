package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentConsentChangeException;

public interface ConsentWriter {

    /** Stores a consent that was just received. */
    void add(Consent consent);

    /**
     * Stores a consent's new state. Fails with {@link ConcurrentConsentChangeException} if the consent changed since it
     * was read, so two answers of the customer can never both be stored.
     */
    void update(Consent consent);
}
