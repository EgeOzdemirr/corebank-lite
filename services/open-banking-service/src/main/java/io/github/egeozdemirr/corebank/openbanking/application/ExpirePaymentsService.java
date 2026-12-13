package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentPaymentChangeException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

/**
 * Closes the payments nobody answered within the authorisation window (ADR-0026), each in its own short transaction,
 * published as {@code system:consent-expiry}, whose job runs it. A payment the customer answered while the job read it
 * is left to that answer.
 */
@Service
public class ExpirePaymentsService {

    private final PaymentQueryService queries;
    private final PaymentRecorder recorder;
    private final Clock clock;

    public ExpirePaymentsService(PaymentQueryService queries, PaymentRecorder recorder, Clock clock) {
        this.queries = queries;
        this.recorder = recorder;
        this.clock = clock;
    }

    public ExpiryRun expireDue(int batchSize) {
        Instant now = clock.instant();
        return ExpiryRun.expireDue(batchSize, limit -> queries.dueToExpire(now, limit), id -> expire(id, now));
    }

    private ExpiryRun.Outcome expire(PaymentId id, Instant now) {
        try {
            return recorder.expireIfDue(id, now) ? ExpiryRun.Outcome.EXPIRED : ExpiryRun.Outcome.NO_LONGER_DUE;
        } catch (ConcurrentPaymentChangeException changed) {
            return ExpiryRun.Outcome.CHANGED_MEANWHILE;
        }
    }
}
