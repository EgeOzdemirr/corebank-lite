package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.PartyNameRefusal;

/** Counts one person's refused notes for the alarm on somebody who tries names (ADR-0034). */
public interface PartyNameRefusalWatch {

    void noticed(PartyNameRefusal refusal);
}
