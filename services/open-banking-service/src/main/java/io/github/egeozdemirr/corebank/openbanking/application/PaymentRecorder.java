package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentEventPublisher;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentInitiated;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentNotFoundException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every change of a payment in one short transaction with its event (ADR-0007): the stored state, the erasure of the
 * payee and the outbox row are written together or not at all. A payment that changed since it was read is not
 * overwritten ({@code ConcurrentPaymentChangeException}). No call to another service runs inside these transactions.
 */
@Service
public class PaymentRecorder {

    private final PaymentReader reader;
    private final PaymentWriter writer;
    private final PaymentEventPublisher publisher;

    public PaymentRecorder(PaymentReader reader, PaymentWriter writer, PaymentEventPublisher publisher) {
        this.reader = reader;
        this.writer = writer;
        this.publisher = publisher;
    }

    /** False if the third party already used the payment's key; nothing is stored then. No event: nothing moved. */
    @Transactional
    public boolean addUnlessKeyUsed(Payment payment) {
        return writer.addUnlessKeyUsed(payment);
    }

    /** The customer's authorisation, stored before transfer-service is asked: only one of two answers wins. */
    @Transactional
    public Payment startAuthorisation(PaymentId id, CustomerLogin login, Instant now) {
        Payment payment = customersPayment(id, login.customer());
        payment.startAuthorisation(login.user(), now);
        writer.update(payment);
        return payment;
    }

    /**
     * transfer-service's definite answer for an AUTHORISING payment. A payment no longer AUTHORISING got its answer
     * through the other path (the customer's request or the recovery) and is returned as it is.
     */
    @Transactional
    public Payment recordOutcome(PaymentId id, TransferOutcome outcome, Actor actor, Instant now) {
        Payment payment = reader.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
        if (payment.status() != PaymentStatus.AUTHORISING) {
            return payment;
        }
        switch (outcome) {
            case TransferOutcome.Created created -> {
                PaymentInitiated initiated = payment.complete(created.transferId(), now);
                writer.update(payment);
                publisher.publish(initiated, actor);
            }
            case TransferOutcome.Refused refused -> {
                PaymentClosed closed = payment.fail(refused.reason(), now);
                writer.update(payment);
                publisher.publish(closed, actor);
            }
        }
        return payment;
    }

    @Transactional
    public Payment reject(PaymentId id, CustomerId customer, Instant now) {
        Payment payment = customersPayment(id, customer);
        PaymentClosed closed = payment.reject(now);
        writer.update(payment);
        publisher.publish(closed, Actor.customer(customer));
        return payment;
    }

    /** Expires the payment if its time is still up when read; false if it was answered meanwhile. */
    @Transactional
    public boolean expireIfDue(PaymentId id, Instant now) {
        Payment payment = reader.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
        if (!payment.isDueToExpire(now)) {
            return false;
        }
        PaymentClosed closed = payment.expire(now);
        writer.update(payment);
        publisher.publish(closed, ConsentRecorder.EXPIRY_ACTOR);
        return true;
    }

    private Payment customersPayment(PaymentId id, CustomerId customer) {
        return reader.findById(id).filter(payment -> payment.belongsTo(customer))
                .orElseThrow(() -> new PaymentNotFoundException(id));
    }
}
