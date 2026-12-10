package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import java.util.Objects;
import java.util.Optional;

/**
 * Who read what under which consent, for the access log: ids and the kind of resource only, never an IBAN, an
 * amount or anything else the answer contained (ADR-0026). The account list names no single account.
 */
public record InformationRead(TppClientId tpp, ConsentId consent, Optional<AccountId> account,
                              InformationResource resource) {

    /** The outcome of a read that was answered; a refused one is recorded with its error code. */
    public static final String SERVED = "SERVED";

    public InformationRead {
        Objects.requireNonNull(tpp, "tpp");
        Objects.requireNonNull(consent, "consent");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(resource, "resource");
    }

    static InformationRead ofAccounts(TppClientId tpp, ConsentId consent) {
        return new InformationRead(tpp, consent, Optional.empty(), InformationResource.ACCOUNTS);
    }

    static InformationRead of(TppClientId tpp, ConsentId consent, AccountId account, InformationResource resource) {
        return new InformationRead(tpp, consent, Optional.of(account), resource);
    }
}
