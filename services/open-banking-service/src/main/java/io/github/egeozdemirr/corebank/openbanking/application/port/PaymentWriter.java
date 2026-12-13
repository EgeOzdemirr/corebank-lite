package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentPaymentChangeException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;

public interface PaymentWriter {

    /**
     * Stores a payment that was just received, unless its third party already used its Idempotency-Key, also by a
     * concurrent request; then nothing is stored and the answer is false.
     */
    boolean addUnlessKeyUsed(Payment payment);

    /**
     * Stores a payment's new state, and erases its payee once it is final. Fails with
     * {@link ConcurrentPaymentChangeException} if the payment changed since it was read.
     */
    void update(Payment payment);
}
