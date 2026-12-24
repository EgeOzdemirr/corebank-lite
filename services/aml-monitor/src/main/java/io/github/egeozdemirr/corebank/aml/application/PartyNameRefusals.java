package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.PartyNameRefusal;

/** Announces a refused note to the audit trail, in the transaction that records it (ADR-0007). Never the name. */
public interface PartyNameRefusals {

    void refused(PartyNameRefusal refusal);
}
