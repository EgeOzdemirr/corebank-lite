package io.github.egeozdemirr.corebank.openbanking.application;

/** What a third party read under a consent; named in the access log and the reads metric (ADR-0026). */
public enum InformationResource {
    ACCOUNTS,
    BALANCE,
    TRANSACTIONS
}
