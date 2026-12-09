package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentEventPublisher;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentGranted;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentNotFoundException;
import java.time.Instant;
import java.util.function.BiFunction;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every change of a consent in one short transaction with its event (ADR-0007): the stored state and the outbox row
 * are written together or not at all. A consent that changed since it was read is not overwritten
 * ({@code ConcurrentConsentChangeException}).
 */
@Service
public class ConsentRecorder {

    /** The job that closes consents whose time is up (ADR-0008); also its lock and metrics name. */
    public static final String EXPIRY_JOB = "consent-expiry";
    static final Actor EXPIRY_ACTOR = Actor.system(EXPIRY_JOB);

    private final ConsentReader reader;
    private final ConsentWriter writer;
    private final ConsentEventPublisher publisher;

    public ConsentRecorder(ConsentReader reader, ConsentWriter writer, ConsentEventPublisher publisher) {
        this.reader = reader;
        this.writer = writer;
        this.publisher = publisher;
    }

    @Transactional
    public void add(Consent consent) {
        writer.add(consent);
    }

    @Transactional
    public Consent authorise(ConsentId id, CustomerId customer, Instant now) {
        Consent consent = customersConsent(id, customer);
        ConsentGranted granted = consent.authorise(now);
        writer.update(consent);
        publisher.publish(granted, Actor.customer(customer));
        return consent;
    }

    @Transactional
    public Consent reject(ConsentId id, CustomerId customer, Instant now) {
        return closeByCustomer(id, customer, now, Consent::reject);
    }

    @Transactional
    public Consent revoke(ConsentId id, CustomerId customer, Instant now) {
        return closeByCustomer(id, customer, now, Consent::revoke);
    }

    /** Expires the consent if its time is still up when read; false if it was answered or closed meanwhile. */
    @Transactional
    public boolean expireIfDue(ConsentId id, Instant now) {
        Consent consent = reader.findById(id).orElseThrow(() -> new ConsentNotFoundException(id));
        if (!consent.isDueToExpire(now)) {
            return false;
        }
        ConsentClosed closed = consent.expire(now);
        writer.update(consent);
        publisher.publish(closed, EXPIRY_ACTOR);
        return true;
    }

    private Consent closeByCustomer(ConsentId id, CustomerId customer, Instant now,
                                    BiFunction<Consent, Instant, ConsentClosed> closing) {
        Consent consent = customersConsent(id, customer);
        ConsentClosed closed = closing.apply(consent, now);
        writer.update(consent);
        publisher.publish(closed, Actor.customer(customer));
        return consent;
    }

    private Consent customersConsent(ConsentId id, CustomerId customer) {
        return reader.findById(id).filter(consent -> consent.belongsTo(customer))
                .orElseThrow(() -> new ConsentNotFoundException(id));
    }
}
