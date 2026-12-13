package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentConsentChangeException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

/**
 * Closes the consents whose time is up (ADR-0026): received ones past their authorisation window, authorised ones
 * past their validity. Each consent expires in its own short transaction, published as {@code system:consent-expiry}.
 * A consent the customer answered while the job read it is left to the customer's answer; if it is still due, the
 * next run expires it.
 */
@Service
public class ExpireConsentsService {

    private final ConsentQueryService queries;
    private final ConsentRecorder recorder;
    private final Clock clock;

    public ExpireConsentsService(ConsentQueryService queries, ConsentRecorder recorder, Clock clock) {
        this.queries = queries;
        this.recorder = recorder;
        this.clock = clock;
    }

    public ExpiryRun expireDue(int batchSize) {
        Instant now = clock.instant();
        return ExpiryRun.expireDue(batchSize, limit -> queries.dueToExpire(now, limit), id -> expire(id, now));
    }

    private ExpiryRun.Outcome expire(ConsentId id, Instant now) {
        try {
            return recorder.expireIfDue(id, now) ? ExpiryRun.Outcome.EXPIRED : ExpiryRun.Outcome.NO_LONGER_DUE;
        } catch (ConcurrentConsentChangeException changed) {
            return ExpiryRun.Outcome.CHANGED_MEANWHILE;
        }
    }
}
