package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentPaymentChangeException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentIdempotencyKey;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentState;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Payments in memory, versioned and keyed like the database: an update of a payment that changed since it was read
 * fails, and a third party's key names one payment. Reads return copies, as rows would be.
 */
public class InMemoryPayments implements PaymentReader, PaymentWriter {

    private final Map<PaymentId, Payment> stored = new LinkedHashMap<>();

    @Override
    public boolean addUnlessKeyUsed(Payment payment) {
        if (findByIdempotencyKey(payment.request().tppClientId(), payment.request().idempotencyKey()).isPresent()) {
            return false;
        }
        stored.put(payment.id(), copy(payment, payment.version()));
        return true;
    }

    @Override
    public void update(Payment payment) {
        Payment current = stored.get(payment.id());
        if (current == null || current.version() != payment.version()) {
            throw new ConcurrentPaymentChangeException(payment.id());
        }
        stored.put(payment.id(), copy(payment, payment.version() + 1));
    }

    @Override
    public Optional<Payment> findById(PaymentId id) {
        return Optional.ofNullable(stored.get(id)).map(payment -> copy(payment, payment.version()));
    }

    @Override
    public Optional<Payment> findByIdempotencyKey(TppClientId tpp, PaymentIdempotencyKey key) {
        return stored.values().stream()
                .filter(payment -> payment.wasRequestedBy(tpp) && payment.request().idempotencyKey().equals(key))
                .findFirst().map(payment -> copy(payment, payment.version()));
    }

    @Override
    public List<Payment> findByCustomer(CustomerId customer) {
        return stored.values().stream().filter(payment -> payment.belongsTo(customer))
                .sorted(Comparator.comparing(Payment::receivedAt).reversed())
                .limit(MAX_LISTED).map(payment -> copy(payment, payment.version())).toList();
    }

    @Override
    public List<PaymentId> findDueToExpire(Instant now, int limit) {
        return stored.values().stream().filter(payment -> payment.isDueToExpire(now)).limit(limit)
                .map(Payment::id).toList();
    }

    @Override
    public List<PaymentId> findAwaitingTransfer(Instant changedBefore, int limit) {
        return stored.values().stream()
                .filter(payment -> payment.status() == PaymentStatus.AUTHORISING
                        && !payment.statusChangedAt().isAfter(changedBefore))
                .limit(limit).map(Payment::id).toList();
    }

    /** Forgets every payment; the Spring test context keeps this fake between tests. */
    public void clear() {
        stored.clear();
    }

    /** Changes a stored payment behind the reader's back, as a concurrent request would. */
    public void changeBehindTheReader(PaymentId id) {
        Payment current = stored.get(id);
        stored.put(id, copy(current, current.version() + 1));
    }

    private static Payment copy(Payment payment, long version) {
        return Payment.restore(payment.id(), payment.request(), payment.receivedAt(),
                payment.authorisationDeadline(),
                new PaymentState(payment.status(), payment.statusChangedAt(), version),
                payment.progress());
    }
}
