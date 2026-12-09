package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentState;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentConsentChangeException;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Consents in memory, versioned like the database: an update of a consent that changed since it was read fails. Reads
 * return copies, as rows would be.
 */
public class InMemoryConsents implements ConsentReader, ConsentWriter {

    private final Map<ConsentId, Consent> stored = new LinkedHashMap<>();

    @Override
    public void add(Consent consent) {
        stored.put(consent.id(), copy(consent, consent.version()));
    }

    @Override
    public void update(Consent consent) {
        Consent current = stored.get(consent.id());
        if (current == null || current.version() != consent.version()) {
            throw new ConcurrentConsentChangeException(consent.id());
        }
        stored.put(consent.id(), copy(consent, consent.version() + 1));
    }

    @Override
    public Optional<Consent> findById(ConsentId id) {
        return Optional.ofNullable(stored.get(id)).map(consent -> copy(consent, consent.version()));
    }

    @Override
    public List<Consent> findByCustomer(CustomerId customer) {
        return stored.values().stream().filter(consent -> consent.belongsTo(customer))
                .sorted(Comparator.comparing(Consent::receivedAt).reversed())
                .limit(MAX_LISTED).map(consent -> copy(consent, consent.version())).toList();
    }

    @Override
    public List<ConsentId> findDueToExpire(Instant now, int limit) {
        return stored.values().stream().filter(consent -> consent.isDueToExpire(now)).limit(limit)
                .map(Consent::id).toList();
    }

    /** Forgets every consent; the Spring test context keeps this fake between tests. */
    public void clear() {
        stored.clear();
    }

    /** Changes a stored consent behind the reader's back, as a concurrent request would. */
    public void changeBehindTheReader(ConsentId id) {
        Consent current = stored.get(id);
        stored.put(id, copy(current, current.version() + 1));
    }

    private static Consent copy(Consent consent, long version) {
        return Consent.restore(consent.id(), consent.request(), consent.receivedAt(), consent.authorisationDeadline(),
                new ConsentState(consent.status(), consent.statusChangedAt(), version));
    }
}
