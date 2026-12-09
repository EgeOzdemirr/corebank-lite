package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.AccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentAccountNotAvailableException;
import java.time.Clock;
import org.springframework.stereotype.Service;

/**
 * The customer's answers to a consent: authorise, reject, revoke (ADR-0026). Only the customer the consent was asked
 * of may answer it. Before authorising, account-service confirms that every account is an open account of this
 * customer; that call runs outside the database transaction, which only stores the answer.
 */
@Service
public class ConsentAnswerService {

    private final ConsentQueryService queries;
    private final ConsentRecorder recorder;
    private final AccountDirectory accounts;
    private final Clock clock;

    public ConsentAnswerService(ConsentQueryService queries, ConsentRecorder recorder, AccountDirectory accounts,
                                Clock clock) {
        this.queries = queries;
        this.recorder = recorder;
        this.accounts = accounts;
        this.clock = clock;
    }

    public Consent authorise(ConsentId id, CustomerId customer) {
        Consent consent = queries.getForCustomer(id, customer);
        for (AccountId account : consent.request().accounts().ids()) {
            requireOpenAccountOf(customer, account, id);
        }
        return recorder.authorise(id, customer, clock.instant());
    }

    public Consent reject(ConsentId id, CustomerId customer) {
        return recorder.reject(id, customer, clock.instant());
    }

    public Consent revoke(ConsentId id, CustomerId customer) {
        return recorder.revoke(id, customer, clock.instant());
    }

    private void requireOpenAccountOf(CustomerId customer, AccountId account, ConsentId consent) {
        boolean available = accounts.find(account).filter(found -> found.isOpenAccountOf(customer)).isPresent();
        if (!available) {
            throw new ConsentAccountNotAvailableException(consent);
        }
    }
}
