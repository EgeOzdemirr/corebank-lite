package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ConsentReader {

    /** The most consents a customer's list shows; a customer has far fewer open ones. */
    int MAX_LISTED = 100;

    Optional<Consent> findById(ConsentId id);

    /** A customer's consents, newest first, at most {@link #MAX_LISTED}. */
    List<Consent> findByCustomer(CustomerId customer);

    /** Open consents whose time is up at {@code now}, oldest deadline first, at most {@code limit}. */
    List<ConsentId> findDueToExpire(Instant now, int limit);
}
