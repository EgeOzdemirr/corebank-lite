package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentIdempotencyKey;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PaymentReader {

    /** The most payments a customer's list shows. */
    int MAX_LISTED = 100;

    Optional<Payment> findById(PaymentId id);

    /** The payment a third party created with this key, if any. */
    Optional<Payment> findByIdempotencyKey(TppClientId tpp, PaymentIdempotencyKey key);

    /** A customer's payments, newest first, at most {@link #MAX_LISTED}. */
    List<Payment> findByCustomer(CustomerId customer);

    /** RECEIVED payments whose authorisation window has passed at {@code now}, oldest deadline first. */
    List<PaymentId> findDueToExpire(Instant now, int limit);

    /** Payments AUTHORISING since before {@code changedBefore}, oldest first: transfer-service's answer was lost. */
    List<PaymentId> findAwaitingTransfer(Instant changedBefore, int limit);
}
