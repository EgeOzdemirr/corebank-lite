package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import java.time.Instant;
import org.springframework.transaction.support.TransactionTemplate;

/** Stores synthetic payments, each under a consent of its own, for the tests against the real database. */
public final class StoredPayments {

    private final ConsentWriter consents;
    private final PaymentWriter payments;
    private final ConsentRules rules;
    private final TransactionTemplate transactions;

    public StoredPayments(ConsentWriter consents, PaymentWriter payments, ConsentRules rules,
                          TransactionTemplate transactions) {
        this.consents = consents;
        this.payments = payments;
        this.rules = rules;
        this.transactions = transactions;
    }

    /** A RECEIVED payment from the first account of a new consent, received at {@code receivedAt}. */
    public Payment received(Instant receivedAt) {
        Consent consent = TestConsents.received(rules, receivedAt);
        Payment payment = TestPayments.received(TestPayments.request(TestConsents.TPP, consent.id(),
                consent.request().customerId(), consent.request().accounts().ids().getFirst()), receivedAt);
        transactions.executeWithoutResult(status -> {
            consents.add(consent);
            payments.addUnlessKeyUsed(payment);
        });
        return payment;
    }

    /** Stores the payment's new state in its own transaction. */
    public void update(Payment payment) {
        transactions.executeWithoutResult(status -> payments.update(payment));
    }
}
