package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.AccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.application.port.AccountInformation;
import io.github.egeozdemirr.corebank.openbanking.application.port.AccountInformationReads;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.AccountNotInConsentException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentAccountNotAvailableException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.DomainException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * Account information for a third party under a customer's consent (ADR-0026). Every read checks again, in this
 * order: the consent is the third party's (else 404), includes account information (403), is authorised and still
 * valid (403), names the account (404), and account-service still reports the account as the customer's and open
 * (409); a consent is never a cached permission. Nothing account-service answers is stored. Every read, answered or
 * refused, is recorded with ids only. Not transactional: the consent is read in its own short transaction, and the
 * calls to account-service run outside any.
 */
@Service
public class AccountInformationService {

    private final ConsentQueryService consents;
    private final AccountDirectory directory;
    private final AccountInformation information;
    private final AccountInformationReads reads;
    private final Clock clock;

    public AccountInformationService(ConsentQueryService consents, AccountDirectory directory,
                                     AccountInformation information, AccountInformationReads reads, Clock clock) {
        this.consents = consents;
        this.directory = directory;
        this.information = information;
        this.reads = reads;
        this.clock = clock;
    }

    /**
     * The consent's accounts that are still the customer's and open, in the consent's order. An account that no
     * longer is is left out, and the others are still listed: one closed account does not end the consent.
     */
    public List<OwnedAccount> accounts(ConsentId id, TppClientId tpp) {
        return recorded(InformationRead.ofAccounts(tpp, id), () -> {
            Consent consent = readableConsent(id, tpp);
            CustomerId customer = consent.request().customerId();
            return consent.request().accounts().ids().stream()
                    .map(account -> availableAccount(account, customer))
                    .flatMap(Optional::stream)
                    .toList();
        });
    }

    public AccountBalance balance(ConsentId id, TppClientId tpp, AccountId account) {
        return recorded(InformationRead.of(tpp, id, account, InformationResource.BALANCE), () -> {
            readableAccount(id, tpp, account);
            return information.balanceOf(account).orElseThrow(() -> new ConsentAccountNotAvailableException(id));
        });
    }

    public EntryPage transactions(ConsentId id, TppClientId tpp, AccountId account, PageRequest page) {
        return recorded(InformationRead.of(tpp, id, account, InformationResource.TRANSACTIONS), () -> {
            readableAccount(id, tpp, account);
            return information.entriesOf(account, page).orElseThrow(() -> new ConsentAccountNotAvailableException(id));
        });
    }

    private void readableAccount(ConsentId id, TppClientId tpp, AccountId account) {
        Consent consent = readableConsent(id, tpp);
        if (!consent.covers(account)) {
            throw new AccountNotInConsentException(id);
        }
        if (availableAccount(account, consent.request().customerId()).isEmpty()) {
            throw new ConsentAccountNotAvailableException(id);
        }
    }

    private Consent readableConsent(ConsentId id, TppClientId tpp) {
        Consent consent = consents.getForTpp(id, tpp);
        consent.requireAccess(ConsentScope.ACCOUNT_INFORMATION, clock.instant());
        return consent;
    }

    private Optional<OwnedAccount> availableAccount(AccountId account, CustomerId customer) {
        return directory.find(account).filter(found -> found.isOpenAccountOf(customer));
    }

    private <T> T recorded(InformationRead read, Supplier<T> action) {
        try {
            T answer = action.get();
            reads.record(read, InformationRead.SERVED);
            return answer;
        } catch (DomainException refused) {
            reads.record(read, refused.errorCode());
            throw refused;
        }
    }
}
