package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditChainCheck;

/** The audit trail's hash chain, walked from its first record on every request. */
public interface AuditChain {

    AuditChainCheck verify();
}
