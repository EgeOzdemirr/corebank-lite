package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Finishes payments whose transfer-service answer was lost (ADR-0026): a payment still AUTHORISING after
 * {@link PaymentRules#transferRecoveryAfter()} is asked about again with the same payment id. transfer-service answers
 * with the transfer it created, or creates it now, or refuses; the answer is stored as {@code system:consent-expiry},
 * whose job runs this. One batch per run: if transfer-service is down, the next run tries again.
 */
@Service
public class RecoverPaymentTransfersService {

    private final PaymentQueryService queries;
    private final PaymentReader reader;
    private final PaymentTransferStep transfers;
    private final PaymentRules rules;
    private final Clock clock;

    public RecoverPaymentTransfersService(PaymentQueryService queries, PaymentReader reader,
                                          PaymentTransferStep transfers, PaymentRules rules, Clock clock) {
        this.queries = queries;
        this.reader = reader;
        this.transfers = transfers;
        this.rules = rules;
        this.clock = clock;
    }

    /** How a run went: payments that got their answer, and payments whose outcome is still unknown. */
    public record RecoveryRun(int answered, int stillUnknown) {
    }

    public RecoveryRun recover(int batchSize) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive: " + batchSize);
        }
        List<PaymentId> waiting = queries.awaitingTransfer(clock.instant().minus(rules.transferRecoveryAfter()),
                batchSize);
        int answered = 0;
        for (PaymentId id : waiting) {
            boolean stillWaiting = reader.findById(id).filter(payment -> payment.status() == PaymentStatus.AUTHORISING)
                    .map(payment -> transfers.requestTransfer(payment, ConsentRecorder.EXPIRY_ACTOR))
                    .map(Payment::status)
                    .filter(status -> status == PaymentStatus.AUTHORISING)
                    .isPresent();
            answered += stillWaiting ? 0 : 1;
        }
        return new RecoveryRun(answered, waiting.size() - answered);
    }
}
