package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.AccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.PaymentAccountNotAvailableException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

/**
 * The customer's answers to a payment (ADR-0026). Authorising checks, in order: the payment is the customer's and
 * waits for an answer; its consent is still authorised and valid, with the PAYMENT_INITIATION scope; account-service
 * reports the debtor account as an open account of the customer. Only then is the authorisation stored and
 * transfer-service asked, as the customer, for the transfer; transfer-service checks ownership, limits and
 * maker-checker again itself.
 */
@Service
public class PaymentAnswerService {

    private final PaymentQueryService payments;
    private final ConsentQueryService consents;
    private final AccountDirectory accounts;
    private final PaymentRecorder recorder;
    private final PaymentTransferStep transfers;
    private final Clock clock;

    public PaymentAnswerService(PaymentQueryService payments, ConsentQueryService consents, AccountDirectory accounts,
                                PaymentRecorder recorder, PaymentTransferStep transfers, Clock clock) {
        this.payments = payments;
        this.consents = consents;
        this.accounts = accounts;
        this.recorder = recorder;
        this.transfers = transfers;
        this.clock = clock;
    }

    /** AUTHORISED or FAILED once transfer-service answered; AUTHORISING while its answer is unknown. */
    public Payment authorise(PaymentId id, CustomerLogin login) {
        Instant now = clock.instant();
        Payment payment = payments.getForCustomer(id, login.customer());
        payment.requireAwaitingAnswer(now);
        Consent consent = consents.getForCustomer(payment.request().consentId(), login.customer());
        consent.requireAccess(ConsentScope.PAYMENT_INITIATION, now);
        requireOpenAccountOf(login.customer(), payment.request().debtorAccountId(), consent);
        Payment authorising = recorder.startAuthorisation(id, login, now);
        return transfers.requestTransfer(authorising, Actor.customer(login.customer()));
    }

    public Payment reject(PaymentId id, CustomerId customer) {
        return recorder.reject(id, customer, clock.instant());
    }

    private void requireOpenAccountOf(CustomerId customer, AccountId account, Consent consent) {
        boolean available = accounts.find(account).filter(found -> found.isOpenAccountOf(customer)).isPresent();
        if (!available || !consent.covers(account)) {
            throw new PaymentAccountNotAvailableException(consent.id());
        }
    }
}
