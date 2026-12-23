package io.github.egeozdemirr.corebank.aml.domain.party;

import java.util.Objects;

/** The two IBANs of a transfer and the beneficiary name its maker entered (ADR-0030). Each masks itself. */
public record PartyDetails(Iban sourceIban, Iban targetIban, PartyName beneficiaryName) {

    public PartyDetails {
        Objects.requireNonNull(sourceIban, "sourceIban");
        Objects.requireNonNull(targetIban, "targetIban");
        Objects.requireNonNull(beneficiaryName, "beneficiaryName");
    }
}
