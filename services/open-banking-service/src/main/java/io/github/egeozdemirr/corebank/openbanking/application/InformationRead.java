package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Who read what under which consent, for the audit trail: ids and the kind of resource only, never an IBAN, an amount
 * or anything else the answer contained (ADR-0026).
 *
 * @param customer who gave the consent; empty while the third party is not known to have it
 * @param accounts the account asked for, or, for the account list, the accounts the answer showed
 */
public record InformationRead(TppClientId tpp, ConsentId consent, Optional<CustomerId> customer,
                              InformationResource resource, List<AccountId> accounts) {

    /** The outcome of a read that was answered; a refused one is recorded with its error code. */
    public static final String SERVED = "SERVED";

    public InformationRead {
        Objects.requireNonNull(tpp, "tpp");
        Objects.requireNonNull(consent, "consent");
        Objects.requireNonNull(customer, "customer");
        Objects.requireNonNull(resource, "resource");
        accounts = List.copyOf(accounts);
    }

    static InformationRead ofAccounts(TppClientId tpp, ConsentId consent) {
        return new InformationRead(tpp, consent, Optional.empty(), InformationResource.ACCOUNTS, List.of());
    }

    static InformationRead of(TppClientId tpp, ConsentId consent, AccountId account, InformationResource resource) {
        return new InformationRead(tpp, consent, Optional.empty(), resource, List.of(account));
    }

    InformationRead about(CustomerId consentsCustomer) {
        return new InformationRead(tpp, consent, Optional.of(consentsCustomer), resource, accounts);
    }

    InformationRead showing(List<AccountId> shown) {
        return new InformationRead(tpp, consent, customer, resource, shown);
    }
}
