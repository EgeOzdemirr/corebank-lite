package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentNotFoundException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads payments for the party they concern: the customer whose account they debit, or the third party that initiated
 * them. Anyone else gets {@code PaymentNotFoundException}, as for a payment that does not exist.
 */
@Service
@Transactional(readOnly = true)
public class PaymentQueryService {

    private final PaymentReader reader;

    public PaymentQueryService(PaymentReader reader) {
        this.reader = reader;
    }

    public Payment getForCustomer(PaymentId id, CustomerId customer) {
        return reader.findById(id).filter(payment -> payment.belongsTo(customer))
                .orElseThrow(() -> new PaymentNotFoundException(id));
    }

    public Payment getForTpp(PaymentId id, TppClientId tpp) {
        return reader.findById(id).filter(payment -> payment.wasRequestedBy(tpp))
                .orElseThrow(() -> new PaymentNotFoundException(id));
    }

    public List<Payment> listForCustomer(CustomerId customer) {
        return reader.findByCustomer(customer);
    }

    /** RECEIVED payments whose authorisation window has passed at {@code now}, for the expiry job. */
    public List<PaymentId> dueToExpire(Instant now, int limit) {
        return reader.findDueToExpire(now, limit);
    }

    /** Payments still AUTHORISING since before {@code changedBefore}, for the recovery. */
    public List<PaymentId> awaitingTransfer(Instant changedBefore, int limit) {
        return reader.findAwaitingTransfer(changedBefore, limit);
    }
}
