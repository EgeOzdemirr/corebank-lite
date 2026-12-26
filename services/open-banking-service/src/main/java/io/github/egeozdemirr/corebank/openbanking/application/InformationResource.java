package io.github.egeozdemirr.corebank.openbanking.application;

/** What a third party read under a consent; named in the event of the read and in the reads metric (ADR-0026). */
public enum InformationResource {
    ACCOUNTS,
    BALANCE,
    TRANSACTIONS
}
