package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.IdempotencyKeyReusedException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentAccountNotAvailableException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * A third party initiates a payment from one of a consent's accounts (ADR-0026). It needs an authorised, valid consent
 * of its own with the PAYMENT_INITIATION scope that covers the account, and it is received waiting for the customer's
 * own authorisation, which binds the amount and the payee. No money moves and no other service is asked yet. A
 * repeated request with the same Idempotency-Key returns the payment the first one created, before any check, as it is
 * now.
 */
@Service
public class RequestPaymentService {

    private final ConsentQueryService consents;
    private final PaymentReader payments;
    private final PaymentRecorder recorder;
    private final PaymentRules rules;
    private final Clock clock;

    public RequestPaymentService(ConsentQueryService consents, PaymentReader payments, PaymentRecorder recorder,
                                 PaymentRules rules, Clock clock) {
        this.consents = consents;
        this.payments = payments;
        this.recorder = recorder;
        this.rules = rules;
        this.clock = clock;
    }

    public PaymentReceipt request(RequestPaymentCommand command) {
        Optional<Payment> earlier = payments.findByIdempotencyKey(command.tpp(), command.idempotencyKey());
        if (earlier.isPresent()) {
            return replay(earlier.get(), command);
        }
        Instant now = clock.instant();
        Consent consent = consents.getForTpp(command.consentId(), command.tpp());
        consent.requireAccess(ConsentScope.PAYMENT_INITIATION, now);
        if (!consent.covers(command.debtorAccountId())) {
            throw new PaymentAccountNotAvailableException(consent.id());
        }
        Payment payment = Payment.receive(PaymentId.newId(), command.toRequest(consent.request().customerId()),
                command.creditor(), rules.authorisationWindow(), now);
        if (recorder.addUnlessKeyUsed(payment)) {
            return new PaymentReceipt(payment, true);
        }
        // A concurrent request with the same key stored its payment first.
        Payment concurrent = payments.findByIdempotencyKey(command.tpp(), command.idempotencyKey())
                .orElseThrow(() -> new IllegalStateException("The key is used, but by no payment"));
        return replay(concurrent, command);
    }

    private static PaymentReceipt replay(Payment earlier, RequestPaymentCommand command) {
        if (!earlier.isRequestFor(command.toRequest(earlier.request().customerId()), command.creditor())) {
            throw new IdempotencyKeyReusedException();
        }
        return new PaymentReceipt(earlier, false);
    }
}
