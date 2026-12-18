package io.github.egeozdemirr.corebank.aml.domain.party;

import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import java.time.Instant;
import java.util.Objects;

/**
 * Who a transfer was between, as its {@code TransferPosted} event says (ADR-0030): the two IBANs and the beneficiary
 * name the maker entered. Found only by the transfer's id; its time is when the transfer happened.
 */
public record TransferParties(TransferId transferId, Instant occurredAt, Iban sourceIban, Iban targetIban,
                              PartyName beneficiaryName) {

    public TransferParties {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(sourceIban, "sourceIban");
        Objects.requireNonNull(targetIban, "targetIban");
        Objects.requireNonNull(beneficiaryName, "beneficiaryName");
    }
}
