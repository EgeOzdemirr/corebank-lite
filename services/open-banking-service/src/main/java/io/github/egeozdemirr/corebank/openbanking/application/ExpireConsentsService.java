package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentConsentChangeException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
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

    /** How a run went: consents expired, and consents that changed while the run read them. */
    public record ExpiryRun(int expired, int changedMeanwhile) {
    }

    public ExpiryRun expireDue(int batchSize) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive: " + batchSize);
        }
        Instant now = clock.instant();
        int expired = 0;
        int changedMeanwhile = 0;
        List<ConsentId> batch;
        int expiredInBatch;
        do {
            batch = queries.dueToExpire(now, batchSize);
            expiredInBatch = 0;
            for (ConsentId id : batch) {
                try {
                    expiredInBatch += recorder.expireIfDue(id, now) ? 1 : 0;
                } catch (ConcurrentConsentChangeException changed) {
                    changedMeanwhile++;
                }
            }
            expired += expiredInBatch;
            // A batch that expired nothing would come back unchanged; stopping keeps the run finite.
        } while (batch.size() == batchSize && expiredInBatch > 0);
        return new ExpiryRun(expired, changedMeanwhile);
    }
}
