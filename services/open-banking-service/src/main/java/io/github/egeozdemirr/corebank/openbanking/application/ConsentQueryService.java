package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentReader;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentNotFoundException;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads consents for the party they concern: the customer they were asked of, or the third party that asked. Anyone
 * else gets {@code ConsentNotFoundException}, as for a consent that does not exist.
 */
@Service
@Transactional(readOnly = true)
public class ConsentQueryService {

    private final ConsentReader reader;

    public ConsentQueryService(ConsentReader reader) {
        this.reader = reader;
    }

    public Consent getForCustomer(ConsentId id, CustomerId customer) {
        return reader.findById(id).filter(consent -> consent.belongsTo(customer))
                .orElseThrow(() -> new ConsentNotFoundException(id));
    }

    public Consent getForTpp(ConsentId id, TppClientId tpp) {
        return reader.findById(id).filter(consent -> consent.wasRequestedBy(tpp))
                .orElseThrow(() -> new ConsentNotFoundException(id));
    }

    public List<Consent> listForCustomer(CustomerId customer) {
        return reader.findByCustomer(customer);
    }

    /** Open consents whose time is up at {@code now}, for the expiry job. */
    public List<ConsentId> dueToExpire(Instant now, int limit) {
        return reader.findDueToExpire(now, limit);
    }
}
