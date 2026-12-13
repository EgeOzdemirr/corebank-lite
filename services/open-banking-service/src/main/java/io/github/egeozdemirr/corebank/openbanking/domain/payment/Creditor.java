package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import java.util.Objects;

/** Who a payment pays: kept only while the customer still has to see it or transfer-service may be asked again. */
public record Creditor(CreditorIban iban, CreditorName name) {

    public Creditor {
        Objects.requireNonNull(iban, "iban");
        Objects.requireNonNull(name, "name");
    }
}
